package com.example.chat.im;

import com.example.chat.account.AccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.*;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.time.Duration;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/** 人工会话实时通知：消息来自数据库，登录和分配关系在每次轮询时重新检查。 */
@Component
@Profile("mysql-tools")
public class ImWebSocketHandler implements WebSocketHandler {
    private final ImMessageService messages;
    private final AccountService accounts;
    private final ObjectMapper mapper;
    private final Set<String> origins;
    public ImWebSocketHandler(ImMessageService messages,AccountService accounts,ObjectMapper mapper,
            @Value("${app.web.allowed-origins:http://127.0.0.1:5173,http://localhost:5173}") String origins) {
        this.messages=messages;this.accounts=accounts;this.mapper=mapper;
        this.origins=Arrays.stream(origins.split(",")).map(String::trim).collect(Collectors.toUnmodifiableSet());
    }
    @Override public Mono<Void> handle(WebSocketSession socket) {
        var info=socket.getHandshakeInfo();
        String origin=info.getHeaders().getOrigin();
        if(origin==null||!origins.contains(origin)) return socket.close(new CloseStatus(1008,"Origin rejected"));
        var query=UriComponentsBuilder.fromUri(info.getUri()).build().getQueryParams();
        String room=query.getFirst("conversationId"),after=query.getFirst("afterSeq");
        long start;
        try {start=after==null?0:Long.parseLong(after);if(start<0)throw new IllegalArgumentException();}
        catch(IllegalArgumentException error){return socket.close(new CloseStatus(1008,"Invalid cursor"));}
        var cookies=info.getCookies().get("CS_SESSION");
        if(cookies==null||cookies.size()!=1) return socket.close(new CloseStatus(1008,"Authentication required"));
        String token=cookies.get(0).getValue();AtomicLong cursor=new AtomicLong(start);
        Flux<WebSocketMessage> outgoing=Flux.interval(Duration.ZERO,Duration.ofSeconds(1))
                .onBackpressureDrop().concatMap(tick->Mono.fromCallable(()->{
                    var identity=accounts.authenticate(token);
                    if(identity==null)throw new IllegalStateException("Session expired");
                    return messages.list(identity,room,cursor.get(),100);
                }).subscribeOn(Schedulers.boundedElastic()))
                .concatMapIterable(batch->batch)
                .map(message->{try {
                    String payload=mapper.writeValueAsString(java.util.Map.of("type","message","message",message));
                    cursor.set(message.seq());return socket.textMessage(payload);
                } catch(Exception error){throw new IllegalStateException(error);}});
        return socket.send(outgoing.takeUntilOther(socket.receive().then()))
                .onErrorResume(error->socket.close(new CloseStatus(1008,"Session unavailable")));
    }
}
