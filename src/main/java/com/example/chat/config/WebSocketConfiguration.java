package com.example.chat.config;
import com.example.chat.websocket.ChatWebSocketHandler;
import org.springframework.context.annotation.*;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;

@Configuration
public class WebSocketConfiguration {
    @Bean SimpleUrlHandlerMapping chatWebSocketMapping(ChatWebSocketHandler handler) {
        return new SimpleUrlHandlerMapping(java.util.Map.of("/ws/chat",handler),-1);
    }
    @Bean WebSocketHandlerAdapter chatWebSocketAdapter() { return new WebSocketHandlerAdapter(); }
}
