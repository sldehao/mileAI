package com.example.chat.security;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;

/**
 * 优先验证数据库登录会话及 CSRF；兼容旧业务 Bearer 摘要，不信任客户端声明的用户 ID。
 */
@Component
@Profile("mysql-tools")
@Order(-200)
public class BusinessIdentityFilter implements WebFilter {
    private final Map<String,String> identities = new HashMap<>();
    private com.example.chat.account.AccountService accounts;
    private boolean allowLegacy=true;
    private long authWindow=System.nanoTime();
    private int authRequests;
    public BusinessIdentityFilter(String config,com.example.chat.account.AccountService accounts) {
        this(config);this.accounts=accounts;this.allowLegacy=false;
    }
    @org.springframework.beans.factory.annotation.Autowired
    public BusinessIdentityFilter(@Value("${business.auth.identities:}") String config,com.example.chat.account.AccountService accounts,
                                  @Value("${business.auth.allow-legacy-bearer:false}") boolean allowLegacy) {
        this(config,accounts);this.allowLegacy=allowLegacy;
    }
    private synchronized boolean authAllowed() {
        if(System.nanoTime()-authWindow>60_000_000_000L){authWindow=System.nanoTime();authRequests=0;}
        return ++authRequests<=40;
    }
    public BusinessIdentityFilter(@Value("${business.auth.identities:}") String config) {
        if(config.isBlank()) return; // 未配置任何凭据时默认拒绝所有业务访问，而不是允许匿名通过。
        for(String entry:config.split(",")) {
            String[] pair=entry.trim().split("=",2);
            if(pair.length!=2 || !pair[0].matches("[a-f0-9]{64}") || !pair[1].matches("[A-Za-z0-9_-]{1,128}"))
                throw new IllegalArgumentException("business.auth.identities 格式应为 SHA256摘要=用户ID");
            if(identities.putIfAbsent(pair[0],pair[1])!=null) throw new IllegalArgumentException("重复的身份摘要");
        }
    }
    /** 账号接口和业务接口共用身份；Cookie 写请求还必须通过 CSRF 校验。 */
    public Mono<Void> filter(ServerWebExchange exchange,WebFilterChain chain) {
        String path=exchange.getRequest().getPath().pathWithinApplication().value();
        boolean business=path.equals("/api/business")||path.startsWith("/api/business/");
        boolean auth=path.startsWith("/api/auth/");
        boolean support=path.startsWith("/api/support/");
        boolean knowledge=path.startsWith("/api/knowledge/");
        boolean rag=path.equals("/api/chat/rag");
        // 引用原文可由已登录用户查看；上传、入库和检索调试属于人工客服管理操作。
        boolean knowledgeAdmin=knowledge&&!path.startsWith("/api/knowledge/chunks/");
        boolean im=path.equals("/api/im")||path.startsWith("/api/im/");
        im=im||path.equals("/ws/im");
        if(!business&&!auth&&!support&&!knowledge&&!rag&&!im)return chain.filter(exchange);
        exchange.getResponse().getHeaders().setCacheControl("no-store");
        boolean write=!Set.of(HttpMethod.GET,HttpMethod.HEAD,HttpMethod.OPTIONS).contains(exchange.getRequest().getMethod());
        if(auth&&write) {
            if(!"XMLHttpRequest".equals(exchange.getRequest().getHeaders().getFirst("X-Requested-With")))return reject(exchange,403,"CSRF_REJECTED");
            if(!authAllowed())return reject(exchange,429,"RATE_LIMITED");
        }
        boolean publicAuth=Set.of("/api/auth/register","/api/auth/login","/api/auth/reset-password").contains(path);
        if(publicAuth)return chain.filter(exchange);
        var authorization=exchange.getRequest().getHeaders().get(HttpHeaders.AUTHORIZATION);
        // 兼容已有自动化测试凭据；仅业务接口接受旧 Bearer 映射，不能进入人工客服或账号管理。
        if(authorization!=null) {
            if(!allowLegacy||!business||authorization.size()!=1||!authorization.get(0).startsWith("Bearer "))return reject(exchange,401,"UNAUTHENTICATED");
            String token=authorization.get(0).substring(7),user=null;
            if(token.length()>=32&&token.length()<=256&&token.matches("[A-Za-z0-9_-]+"))user=identities.get(com.example.chat.account.AccountSecrets.digest(token));
            if(user==null)return reject(exchange,401,"UNAUTHENTICATED");
            final String verified=user;
            return chain.filter(exchange.mutate().principal(Mono.just((Principal)()->verified)).build());
        }
        var cookies=exchange.getRequest().getCookies().get("CS_SESSION");
        if(accounts==null||cookies==null||cookies.size()!=1)return reject(exchange,401,"UNAUTHENTICATED");
        return Mono.fromCallable(()->Optional.ofNullable(accounts.authenticate(cookies.get(0).getValue())))
            .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic())
            .flatMap(result->{
                if(result.isEmpty())return reject(exchange,401,"UNAUTHENTICATED");
                var identity=result.get();
                if(write&&!com.example.chat.account.AccountSecrets.equal(identity.csrf(),exchange.getRequest().getHeaders().getFirst("X-CSRF-Token")))return reject(exchange,403,"CSRF_REJECTED");
                if((support||knowledgeAdmin)&&!"SUPPORT".equals(identity.role()))return reject(exchange,403,"FORBIDDEN");
                return chain.filter(exchange.mutate().principal(Mono.just(identity)).build());
            }).onErrorResume(ResponseStatusException.class,e->reject(exchange,e.getStatusCode().value(),"AUTH_UNAVAILABLE"));
    }
    private Mono<Void> reject(ServerWebExchange exchange,int status,String code) {
        exchange.getResponse().setStatusCode(HttpStatusCode.valueOf(status));
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        byte[] body=("{\"code\":\""+code+"\",\"message\":\"请求未授权或验证失败，请检查登录状态\"}").getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
    }
}
