package com.example.chat;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 应用启动入口，负责启动 Spring Boot 并扫描组件。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ChatApplication {

    public static void main(String[] args) {
        // 默认启动完整客服功能；显式指定其他 Profile 时仍以启动参数为准。
        SpringApplication application = new SpringApplication(ChatApplication.class);
        application.setDefaultProperties(java.util.Map.of(
                "spring.profiles.default", "mysql-tools",
                // 本机数据库凭证不提交 Git；从工程根目录启动时加载。
                "spring.config.import", "optional:file:.local/application-local.properties"));
        application.run(args);
    }
}
