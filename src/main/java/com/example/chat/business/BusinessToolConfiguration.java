package com.example.chat.business;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
/**
 * 业务组件装配：在 mysql-tools 环境中创建数据库连接、业务查询和轨迹存储组件。
 */
@Configuration(proxyBeanMethods=false)
@Profile("mysql-tools")
public class BusinessToolConfiguration {
    @Bean JdbcBusinessQueries.Connections businessConnections(
        @Value("${customer-service.business.jdbc-url}") String url,
        @Value("${customer-service.business.username}") String username,
        @Value("${customer-service.business.password}") String password) {
        if (!url.startsWith("jdbc:mysql://")) throw new IllegalArgumentException("必须配置 MySQL JDBC 地址");
        var properties = new java.util.Properties();
        properties.setProperty("user", username);
        properties.setProperty("password", password);
        properties.setProperty("connectTimeout", "3000");
        properties.setProperty("socketTimeout", "5000");
        properties.setProperty("connectionTimeZone", "UTC");
        properties.setProperty("forceConnectionTimeZoneToSession", "true");
        return () -> java.sql.DriverManager.getConnection(url,properties);
    }
    @Bean BusinessQueries businessQueries(JdbcBusinessQueries.Connections connections) {
        return new JdbcBusinessQueries(connections);
    }
    @Bean WorkflowJournal workflowJournal(JdbcBusinessQueries.Connections connections, com.fasterxml.jackson.databind.ObjectMapper mapper) {
        return new WorkflowJournal(connections,mapper);
    }
}
