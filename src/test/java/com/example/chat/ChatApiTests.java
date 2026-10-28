package com.example.chat;

import com.example.chat.config.LlmProperties;
import com.example.chat.controller.*;
import com.example.chat.service.LargeModelClient;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.reactive.server.WebTestClient;

import org.springframework.web.client.RestClient;
import java.net.SocketTimeoutException;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;



class ChatApiTests {
    MockRestServiceServer server;
    WebTestClient mvc;

    @BeforeEach void setup() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var client = new LargeModelClient(new LlmProperties("test-key",
                "https://example.com/chat", "demo", 0.7, 100, 1000, 1000), builder.build());
        var redis = org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        var values = org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class);
        org.mockito.Mockito.when(redis.opsForValue()).thenReturn(values);
        org.mockito.Mockito.when(values.setIfAbsent(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn(true);
        org.mockito.Mockito.when(redis.execute(org.mockito.ArgumentMatchers.any(org.springframework.data.redis.core.script.RedisScript.class), org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString())).thenReturn(1L);
        var conversations = new com.example.chat.service.ConversationService(redis, client, new com.fasterxml.jackson.databind.ObjectMapper(),5,8192,86400);
        mvc = WebTestClient.bindToController(new ChatController(conversations))
                .controllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test void returnsReplyAndUsage() throws Exception {
        server.expect(requestTo("https://example.com/chat"))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.messages[0].role").value("system"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.messages[1].content").value("你好"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.max_completion_tokens").value(100))
                .andRespond(withSuccess("""
                    {"model":"demo","choices":[{"message":{"content":"您好"},"finish_reason":"stop"}],
                     "usage":{"prompt_tokens":5,"completion_tokens":2,"total_tokens":7}}
                    """, MediaType.APPLICATION_JSON));
        request(json("你好"))
                .expectStatus().isOk().expectBody().jsonPath("$.reply").isEqualTo("您好")
                .jsonPath("$.usage.total_tokens").isEqualTo(7);
        server.verify();
    }

    @Test void rejectsBlank() throws Exception {
        request(json("  ")).expectStatus().isBadRequest().expectBody();
        server.verify();
    }
    @Test void rejectsLongMessage() throws Exception {
        request(json("a".repeat(8001))).expectStatus().isBadRequest().expectBody();
    }
    @Test void rejectsMalformedJson() throws Exception {
        request("{").expectStatus().isBadRequest().expectBody().jsonPath("$.code").isEqualTo("INVALID_JSON");
    }
    @Test void hidesUpstreamErrors() throws Exception {
        server.expect(anything()).andRespond(withUnauthorizedRequest().body("secret-provider-detail"));
        request(json("hi")).expectStatus().isEqualTo(502).expectBody()
                .jsonPath("$.code").isEqualTo("MODEL_HTTP_ERROR")
                ;
    }
    @Test void handlesTimeout() throws Exception {
        server.expect(anything()).andRespond(withException(new SocketTimeoutException()));
        request(json("hi")).expectStatus().isEqualTo(504).expectBody();
    }
    @Test void handlesEmptyChoices() throws Exception {
        server.expect(anything()).andRespond(withSuccess(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("choices", java.util.List.of())), MediaType.APPLICATION_JSON));
        request(json("hi")).expectStatus().isEqualTo(502).expectBody();
    }
    String json(String message) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(java.util.Map.of("message", message));
    }
    WebTestClient.ResponseSpec request(String body) throws Exception {
        return mvc.post().uri("/api/chat").contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }
}
