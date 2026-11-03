package com.example.chat.websocket;
import com.example.chat.service.ConversationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;
import java.time.Duration;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class ChatWebSocketTests {
    ConversationService service=mock(ConversationService.class);
    ChatWebSocketHandler handler=new ChatWebSocketHandler(service,new ObjectMapper(),2);
    String chat="{\"type\":\"chat\",\"requestId\":\"r1\",\"conversationId\":\"c1\",\"message\":\"hi\"}";
    @Test void mapsStreamAndPreservesRequestId() {
        when(service.stream("c1","hi")).thenReturn(Flux.just(
            ServerSentEvent.builder(new ConversationService.StreamEvent("c1","你好",null)).event("delta").build(),
            ServerSentEvent.builder(new ConversationService.StreamEvent("c1","",null)).event("done").build()));
        var events=handler.newChannel().accept(chat).collectList().block();
        assertEquals("delta",events.get(0).type());
        assertEquals("r1",events.get(0).requestId());
        assertEquals("你好",events.get(0).text());
        assertEquals("done",events.get(1).type());
    }
    @Test void invalidInputNeverCallsModel() {
        var channel=handler.newChannel();
        assertEquals("INVALID_JSON",channel.accept("{").blockFirst().code());
        assertEquals("INVALID_INPUT",channel.accept("{}").blockFirst().code());
        verifyNoInteractions(service);
    }
    @Test void busyCancelAndDisconnectPropagateCancellation() {
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        when(service.stream("c1","hi")).thenReturn(Flux.<ServerSentEvent<ConversationService.StreamEvent>>never().doOnCancel(()->cancelled.set(true)));
        var channel=handler.newChannel();
        var subscription=channel.accept(chat).subscribe();
        assertEquals("CONNECTION_BUSY",channel.accept(chat).blockFirst().code());
        assertEquals("cancelled",channel.accept("{\"type\":\"cancel\",\"requestId\":\"r1\"}").blockFirst().type());
        assertTrue(cancelled.get());
        cancelled.set(false);
        var second=channel.accept(chat).subscribe();
        channel.close();
        assertTrue(cancelled.get());
        subscription.dispose();second.dispose();
    }
    @Test void connectionChannelsAreIndependent() {
        when(service.stream(any(),anyString())).thenReturn(Flux.never());
        var first=handler.newChannel().accept(chat).subscribe();
        var other=handler.newChannel();
        assertEquals("pong",other.accept("{\"type\":\"ping\",\"requestId\":\"p1\"}").blockFirst().type());
        first.dispose();
    }
}
