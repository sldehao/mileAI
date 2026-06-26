# LLM Chat Demo

一个最小 Spring Boot 示例，提供 `POST /chat` 接口，并用 Java 调用 OpenAI 兼容的大模型 API。

## 配置

通过环境变量配置：

```bash
export LLM_API_KEY="你的 API Key"
export LLM_API_URL="https://api.openai.com/v1/chat/completions"
export LLM_MODEL="gpt-4o-mini"
```

如果使用其他 OpenAI 兼容厂商，替换 `LLM_API_URL` 和 `LLM_MODEL` 即可。

## 启动

```bash
mvn spring-boot:run
```

## 调用

```bash
curl -X POST http://localhost:8080/chat \
  -H "Content-Type: text/plain" \
  -d "你好，介绍一下 Spring Boot"
```
