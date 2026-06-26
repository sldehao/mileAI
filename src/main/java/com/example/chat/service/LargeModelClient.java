package com.example.chat.service;

import com.example.chat.config.LlmProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class LargeModelClient {

    private final LlmProperties properties;
    private final RestClient restClient;

    public LargeModelClient(LlmProperties properties, RestClient.Builder restClientBuilder) {
        this.properties = properties;
        this.restClient = restClientBuilder.build();
    }

    public String chat(String msg) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先设置 LLM_API_KEY 环境变量");
        }

        ChatRequest request = new ChatRequest(
                properties.model(),
                List.of(new Message("user", msg)),
                properties.temperature()
        );

        try {
            ChatResponse response = restClient.post()
                    .uri(properties.apiUrl())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ChatResponse.class);

            if (response == null || response.choices() == null || response.choices().isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "大模型 API 没有返回结果");
            }

            Message message = response.choices().get(0).message();
            if (message == null || message.content() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "大模型 API 返回格式异常");
            }

            return message.content();
        } catch (RestClientResponseException ex) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "大模型 API 调用失败：" + ex.getResponseBodyAsString(),
                    ex
            );
        }
    }

    private record ChatRequest(String model, List<Message> messages, Double temperature) {
    }

    private record ChatResponse(List<Choice> choices) {
    }

    private record Choice(Message message) {
    }

    private record Message(String role, String content) {
    }
}
