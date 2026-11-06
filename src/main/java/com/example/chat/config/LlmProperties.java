package com.example.chat.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 聊天模型配置：包含调用地址、密钥、模型名称、温度、输出上限和超时。
 */
@ConfigurationProperties(prefix = "llm")
public record LlmProperties(String apiKey, String apiUrl, String model, Double temperature,
                            int maxCompletionTokens, int connectTimeoutMs, int readTimeoutMs) {
}
