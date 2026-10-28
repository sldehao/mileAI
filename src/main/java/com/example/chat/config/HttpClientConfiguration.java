package com.example.chat.config;
import org.springframework.context.annotation.*;
import org.springframework.web.client.RestClient;

@Configuration
public class HttpClientConfiguration {
    @Bean
    @Scope("prototype")
    RestClient.Builder restClientBuilder() { return RestClient.builder(); }
}
