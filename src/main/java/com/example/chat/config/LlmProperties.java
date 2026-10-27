package com.example.chat.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "llm")
public record LlmProperties(String apiKey, String apiUrl, String model, Double temperature,
                            int maxCompletionTokens, int connectTimeoutMs, int readTimeoutMs) {
}
