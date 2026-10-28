package com.example.chat;

import com.example.chat.config.ApiTrafficFilter;
import com.example.chat.controller.*;
import com.example.chat.service.ConversationService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import reactor.core.publisher.Flux;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class GovernanceIntegrationTests {
    @Test void rateLimitReturns429AndRequestId() {
        var service=mock(ConversationService.class);
        when(service.chat(any(),anyString())).thenReturn(new ConversationService.Result("test","hi","demo",null,"STOP"));
        var client=WebTestClient.bindToController(new ChatController(service))
                .controllerAdvice(new ApiExceptionHandler()).webFilter(new ApiTrafficFilter(1,2)).build();
        client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"hi\"}").exchange().expectStatus().isOk().expectHeader().exists("X-Request-Id");
        client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"hi\"}").exchange().expectStatus().isEqualTo(429)
                .expectHeader().exists("Retry-After").expectBody().jsonPath("$.code").isEqualTo("RATE_LIMITED");
        verify(service,times(1)).chat(any(),anyString());
    }
    @Test void unexpectedErrorsAreSanitized() {
        var service=mock(ConversationService.class);
        when(service.chat(any(),anyString())).thenThrow(new IllegalStateException("secret"));
        var client=WebTestClient.bindToController(new ChatController(service))
                .controllerAdvice(new ApiExceptionHandler()).build();
        client.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"message\":\"hi\"}").exchange().expectStatus().is5xxServerError()
                .expectBody().jsonPath("$.code").isEqualTo("INTERNAL_ERROR")
                .jsonPath("$.message").isEqualTo("服务暂时不可用");
    }
}
