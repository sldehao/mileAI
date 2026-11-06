package com.example.chat.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.server.*;
import reactor.core.publisher.Mono;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 请求治理过滤器：限制请求速率及并发数，记录请求标识和耗时。
 */
@Component
@Order(-100)
public class ApiTrafficFilter implements WebFilter {
    private final int requestsPerMinute, maxConcurrent;
    private long window=System.nanoTime();
    private int requests,active;
    private final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(getClass());
    public ApiTrafficFilter(@Value("${chat.governance.requests-per-minute:60}") int rpm,
                            @Value("${chat.governance.max-concurrent:8}") int concurrent) {
        if(rpm<1 || concurrent<1) throw new IllegalArgumentException("限流参数必须为正数");
        requestsPerMinute=rpm;maxConcurrent=concurrent;
    }
    private synchronized boolean acquire() {
        long now=System.nanoTime();
        if(now-window>=60_000_000_000L) {window=now;requests=0;}
        if(requests>=requestsPerMinute || active>=maxConcurrent) return false;
        requests++;active++;return true;
    }
    private synchronized void release() { active--; }
    public Mono<Void> filter(ServerWebExchange exchange,WebFilterChain chain) {
        if(!exchange.getRequest().getPath().value().startsWith("/api/chat") && !exchange.getRequest().getPath().value().startsWith("/api/business") && !exchange.getRequest().getPath().value().startsWith("/api/support")) return chain.filter(exchange);
        return Mono.defer(() -> {
            String id=UUID.randomUUID().toString();
            exchange.getResponse().getHeaders().set("X-Request-Id",id);
            exchange.getAttributes().put("requestId",id);
            long start=System.nanoTime();
            if(!acquire()) {
                log.warn("requestId={} rejected=RATE_LIMITED",id);
                exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
                exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
                exchange.getResponse().getHeaders().set("Retry-After","60");
                byte[] body="{\"code\":\"RATE_LIMITED\",\"message\":\"请求过于频繁或并发过多，请稍后重试\"}".getBytes(StandardCharsets.UTF_8);
                return exchange.getResponse().writeWith(Mono.just(exchange.getResponse().bufferFactory().wrap(body)));
            }
            log.info("requestId={} method={} path={} started",id,exchange.getRequest().getMethod(),exchange.getRequest().getPath().value());
            return Mono.defer(() -> chain.filter(exchange)).doFinally(signal -> {
                release();
                log.info("requestId={} status={} durationMs={} signal={}",id,exchange.getResponse().getStatusCode(),
                        (System.nanoTime()-start)/1_000_000,signal);
            });
        });
    }
}
