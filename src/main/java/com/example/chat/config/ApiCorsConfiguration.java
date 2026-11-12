package com.example.chat.config;

import java.util.Arrays;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * 浏览器 API 跨域配置：仅允许配置中的前端地址携带 Cookie，禁止通配符来源。
 * Vite 本地代理通常不触发 CORS；此配置用于前后端端口直连或部署时的受控跨域。
 */
@Configuration
public class ApiCorsConfiguration {
    @Bean
    CorsWebFilter apiCorsWebFilter(@Value("${app.web.allowed-origins:http://127.0.0.1:5173,http://localhost:5173}") String allowedOrigins) {
        var cors = new CorsConfiguration();
        Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(value -> !value.isBlank()).forEach(origin -> {
            if ("*".equals(origin)) throw new IllegalArgumentException("携带 Cookie 的跨域请求不能使用通配来源");
            cors.addAllowedOrigin(origin);
        });
        cors.setAllowCredentials(true);
        cors.addAllowedMethod("GET"); cors.addAllowedMethod("POST"); cors.addAllowedMethod("OPTIONS");
        cors.addAllowedHeader("Content-Type"); cors.addAllowedHeader("X-Requested-With"); cors.addAllowedHeader("X-CSRF-Token");
        cors.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return new CorsWebFilter(source);
    }
}
