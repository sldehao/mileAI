package com.example.chat.config;
import com.example.chat.websocket.ChatWebSocketHandler;
import org.springframework.context.annotation.*;
import org.springframework.web.reactive.handler.SimpleUrlHandlerMapping;
import org.springframework.web.reactive.socket.server.support.WebSocketHandlerAdapter;

/**
 * WebSocket 路由配置，将聊天连接交给消息处理器。
 */
@Configuration
public class WebSocketConfiguration {
    @Bean SimpleUrlHandlerMapping chatWebSocketMapping(ChatWebSocketHandler handler,org.springframework.beans.factory.ObjectProvider<com.example.chat.im.ImWebSocketHandler> im) {
        java.util.Map<String,Object> routes=new java.util.HashMap<>();routes.put("/ws/chat",handler);
        var imHandler=im.getIfAvailable();if(imHandler!=null)routes.put("/ws/im",imHandler);
        return new SimpleUrlHandlerMapping(routes,-1);
    }
    @Bean WebSocketHandlerAdapter chatWebSocketAdapter() { return new WebSocketHandlerAdapter(); }
}
