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

/** Server-managed SHA-256 token digests mapped to business users. No client user-id trust. */
@Component
@Profile("mysql-tools")
@Order(-200)
public class BusinessIdentityFilter implements WebFilter {
    private final Map<String,String> identities = new HashMap<>();
    public BusinessIdentityFilter(@Value("${business.auth.identities:}") String config) {
        if(config.isBlank()) return; // deny all when no credentials are provisioned
        for(String entry:config.split(",")) {
            String[] pair=entry.trim().split("=",2);
            if(pair.length!=2 || !pair[0].matches("[a-f0-9]{64}") || !pair[1].matches("[A-Za-z0-9_-]{1,128}"))
                throw new IllegalArgumentException("business.auth.identities 格式应为 SHA256摘要=用户ID");
            if(identities.putIfAbsent(pair[0],pair[1])!=null) throw new IllegalArgumentException("重复的身份摘要");
        }
    }
    public Mono<Void> filter(ServerWebExchange exchange,WebFilterChain chain) {
        String path=exchange.getRequest().getPath().pathWithinApplication().value();
        if(!path.equals("/api/business") && !path.startsWith("/api/business/")) return chain.filter(exchange);
        var headers=exchange.getRequest().getHeaders().get(HttpHeaders.AUTHORIZATION);
        String user=null;
        if(headers!=null && headers.size()==1 && headers.get(0).startsWith("Bearer ")) {
            String token=headers.get(0).substring(7);
            if(token.length()>=32 && token.length()<=256 && token.matches("[A-Za-z0-9_-]+")) {
                try {user=identities.get(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))));}
                catch(NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
            }
        }
        if(user==null) {
            var response=exchange.getResponse();response.setStatusCode(HttpStatus.UNAUTHORIZED);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE,"Bearer");
            return response.writeWith(Mono.just(response.bufferFactory().wrap("{\"code\":\"UNAUTHENTICATED\",\"message\":\"请提供有效身份凭据\"}".getBytes(StandardCharsets.UTF_8))));
        }
        final String verified=user;
        return chain.filter(exchange.mutate().principal(Mono.just((Principal)()->verified)).build());
    }
}
