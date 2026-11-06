package com.example.chat.websocket;

import com.example.chat.service.ConversationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.*;
import reactor.core.publisher.*;
import java.time.Duration;
import java.util.concurrent.atomic.*;
import java.util.concurrent.Semaphore;

/**
 * WebSocket 消息处理器：处理聊天、心跳和取消请求，并转发流式会话事件。
 */
@Component
public class ChatWebSocketHandler implements WebSocketHandler {
    private final ConversationService conversations;
    private final ObjectMapper json;
    private final Semaphore connections;

    /**
     *  构造函数
     */
    public ChatWebSocketHandler(ConversationService conversations,ObjectMapper json,
            @org.springframework.beans.factory.annotation.Value("${chat.websocket.max-connections:32}") int maximum) {
        if(maximum<1) throw new IllegalArgumentException("WebSocket 连接上限必须为正");
        this.conversations=conversations;this.json=json;connections=new Semaphore(maximum);
    }
    /**
     * 客户端 WebSocket 指令：类型、请求编号、会话编号和用户消息。
     */
    public record Command(String type,String requestId,String conversationId,String message) {}
    public record Event(String type,String requestId,String conversationId,String text,String code) {}
    public class Channel {
        private final AtomicReference<Running> active=new AtomicReference<>();
        private long window=System.nanoTime();
        private int count;
        private record Running(String requestId,Sinks.Empty<Void> cancel) {}
        private synchronized boolean allowed() {
            long now=System.nanoTime();
            if(now-window>=60_000_000_000L) {window=now;count=0;}
            return ++count<=60;
        }
        public void close() {
            Running running=active.get();
            if(running!=null) running.cancel().tryEmitEmpty();
        }
        public Flux<Event> accept(String payload) {
            return Flux.defer(() -> {
                if(!allowed()) return Flux.just(error(null,"RATE_LIMITED","消息过于频繁"));
                Command command;
                try { command=json.readValue(payload,Command.class); }
                catch(Exception ex) { return Flux.just(error(null,"INVALID_JSON","无效 JSON 消息")); }
                if(command==null || command.requestId()==null || !command.requestId().matches("[A-Za-z0-9_-]{1,64}"))
                    return Flux.just(error(null,"INVALID_INPUT","requestId 格式无效"));
                String id=command.requestId();
                if("ping".equals(command.type())) return Flux.just(new Event("pong",id,null,"",null));
                if("cancel".equals(command.type())) {
                    Running running=active.get();
                    if(running==null || !running.requestId().equals(id)) return Flux.just(error(id,"NO_ACTIVE_REQUEST","没有匹配的生成任务"));
                    running.cancel().tryEmitEmpty();
                    return Flux.just(new Event("cancelled",id,null,"",null));
                }
                if(!"chat".equals(command.type()) || command.message()==null || command.message().isBlank()
                        || command.message().length()>8000 || (command.conversationId()!=null && !command.conversationId().matches("[A-Za-z0-9_-]{1,64}")))
                    return Flux.just(error(id,"INVALID_INPUT","消息类型、内容或会话 ID 无效"));
                Running running=new Running(id,Sinks.empty());
                if(!active.compareAndSet(null,running)) return Flux.just(error(id,"CONNECTION_BUSY","当前连接正在生成回答"));
                return Flux.defer(() -> conversations.stream(command.conversationId(),command.message()))
                        .takeUntilOther(running.cancel().asMono())
                        .map(event -> new Event(event.event(),id,event.data().conversationId(),event.data().text(),event.data().code()))
                        .onErrorReturn(error(id,"STREAM_FAILED","流式请求失败"))
                        .doFinally(signal -> active.compareAndSet(running,null));
            });
        }
    }
    public Channel newChannel() { return new Channel(); }
    private Event error(String id,String code,String message) { return new Event("error",id,null,message,code); }
    @Override public Mono<Void> handle(WebSocketSession session) {
        return Mono.defer(() -> {
            if(!connections.tryAcquire()) return session.close(new CloseStatus(1013,"Connection limit"));
            Channel channel=newChannel();
            var output=session.receive().doOnTerminate(channel::close)
                    .map(message -> message.getType()==WebSocketMessage.Type.TEXT ? message.getPayloadAsText() : "")
                    .timeout(Duration.ofMinutes(5))
                    .flatMap(payload -> channel.accept(payload),8,1)
                    .onBackpressureBuffer(256)
                    .map(event -> {
                        try { return session.textMessage(json.writeValueAsString(event)); }
                        catch(Exception ex) { throw new IllegalStateException("WebSocket serialization failed"); }
                    });
            return session.send(output).doFinally(signal -> { channel.close(); connections.release(); });
        });
    }
}
