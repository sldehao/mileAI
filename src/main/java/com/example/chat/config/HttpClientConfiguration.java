package com.example.chat.config;
import org.springframework.context.annotation.*;
import org.springframework.web.client.RestClient;

/**
 * HTTP 客户端配置，为模型调用提供 Spring 管理的客户端构建器。
 */
@Configuration
public class HttpClientConfiguration {
    @Bean
    @Scope("prototype")
    RestClient.Builder restClientBuilder() { return RestClient.builder(); }
}
