package com.example.chat.service;

import com.example.chat.config.LlmProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.*;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.*;

@Service
public class LargeModelClient {
    private final LlmProperties properties;
    private final RestClient client;

    @org.springframework.beans.factory.annotation.Autowired
    public LargeModelClient(LlmProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        URI uri = URI.create(properties.apiUrl());
        if (!Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                || properties.model() == null || properties.model().isBlank()
                || properties.maxCompletionTokens() < 1 || properties.connectTimeoutMs() < 1
                || properties.readTimeoutMs() < 1
                || (properties.temperature() != null && (!Double.isFinite(properties.temperature())
                    || properties.temperature() < 0 || properties.temperature() > 2))) {
            throw new IllegalArgumentException("请检查 llm 地址、模型、Token 上限、温度和超时配置");
        }
        var factory = new SimpleClientHttpRequestFactory();
        String proxyUrl = System.getenv("LLM_PROXY_URL");
        if (proxyUrl != null && !proxyUrl.isBlank()) {
            URI proxy = URI.create(proxyUrl);
            if (!"http".equals(proxy.getScheme()) || proxy.getHost() == null || proxy.getPort() < 1) {
                throw new IllegalArgumentException("LLM_PROXY_URL 必须为 http://主机:端口");
            }
            factory.setProxy(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                    new java.net.InetSocketAddress(proxy.getHost(), proxy.getPort())));
        } else {
            factory.setProxy(java.net.Proxy.NO_PROXY);
        }
        factory.setConnectTimeout(properties.connectTimeoutMs());
        factory.setReadTimeout(properties.readTimeoutMs());
        this.client = builder.requestFactory(factory).build();
    }

    public LargeModelClient(LlmProperties properties, RestClient client) {
        this.properties = properties;
        this.client = client;
    }

    @org.springframework.beans.factory.annotation.Value("${customer-service.system-prompt}")
    private String systemPrompt = "你是专业的 AI 客服。不得编造订单、政策或查询结果。";

    public static long estimate(String text) {
        return text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 16L;
    }
    public long baseBudget(String message) {
        return estimate(systemPrompt) + estimate(message) + properties.maxCompletionTokens() + 256L;
    }
    public ChatResult chat(String message) { return chat(message, List.of()); }

    public ChatResult chat(String message, List<ConversationService.Turn> history) {
        return chatWithPrompt(message, history, systemPrompt);
    }

    public ChatResult groundedChat(String instructions, String message) {
        return chatWithPrompt(message, List.of(), instructions);
    }

    private ChatResult chatWithPrompt(String message, List<ConversationService.Turn> history, String instructions) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ChatFailure(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_NOT_CONFIGURED", "模型服务尚未配置");
        }
        var chatClient = buildChatClient();
        try {
            List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
            for (var turn : history) {
                messages.add(new org.springframework.ai.chat.messages.UserMessage(turn.user()));
                messages.add(new org.springframework.ai.chat.messages.AssistantMessage(turn.assistant()));
            }
            messages.add(new org.springframework.ai.chat.messages.UserMessage(message));
            var response = chatClient.prompt().system(instructions).messages(messages).call().chatResponse();
            if (response == null || response.getResult() == null
                    || response.getResult().getOutput().getText() == null) {
                throw new ChatFailure(HttpStatus.BAD_GATEWAY, "INVALID_MODEL_RESPONSE", "模型服务返回格式异常");
            }
            var usage = response.getMetadata().getUsage();
            return new ChatResult(response.getResult().getOutput().getText(),
                    response.getMetadata().getModel(),
                    usage == null ? null : new Usage(usage.getPromptTokens(), usage.getCompletionTokens(), usage.getTotalTokens()),
                    response.getResult().getMetadata().getFinishReason());
        } catch (RestClientResponseException ex) {
            org.slf4j.LoggerFactory.getLogger(LargeModelClient.class)
                    .warn("Model API HTTP status={}", ex.getStatusCode().value());
            throw new ChatFailure(HttpStatus.BAD_GATEWAY, "MODEL_HTTP_ERROR", "模型服务调用失败，请稍后重试");
        } catch (ResourceAccessException ex) {
            Throwable cause = ex;
            while (cause != null) {
                if (cause instanceof SocketTimeoutException) {
                    throw new ChatFailure(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "模型服务响应超时");
                }
                cause = cause.getCause();
            }
            throw new ChatFailure(HttpStatus.BAD_GATEWAY, "MODEL_CONNECTION_ERROR", "无法连接模型服务");
        } catch (org.springframework.ai.retry.NonTransientAiException | org.springframework.ai.retry.TransientAiException ex) {
            throw new ChatFailure(HttpStatus.BAD_GATEWAY, "MODEL_HTTP_ERROR", "模型服务调用失败，请稍后重试");
        } catch (RestClientException ex) {
            throw new ChatFailure(HttpStatus.BAD_GATEWAY, "INVALID_MODEL_RESPONSE", "模型服务返回格式异常");
        }
    }

    private org.springframework.web.reactive.function.client.WebClient.Builder streamWebClient() {
        var builder = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofMillis(properties.connectTimeoutMs()));
        String proxy = System.getenv("LLM_PROXY_URL");
        if (proxy != null && !proxy.isBlank()) {
            URI uri = URI.create(proxy);
            builder.proxy(java.net.ProxySelector.of(new java.net.InetSocketAddress(uri.getHost(), uri.getPort())));
        }
        return org.springframework.web.reactive.function.client.WebClient.builder()
                .clientConnector(new org.springframework.http.client.reactive.JdkClientHttpConnector(builder.build()));
    }

    private org.springframework.ai.chat.client.ChatClient buildChatClient() {
        var options = org.springframework.ai.openai.OpenAiChatOptions.builder()
                .model(properties.model()).temperature(properties.temperature())
                .maxCompletionTokens(properties.maxCompletionTokens()).build();
        URI endpoint = URI.create(properties.apiUrl());
        String path = endpoint.getRawPath();
        if (path == null || path.isBlank()) path = "/v1/chat/completions";
        var api = org.springframework.ai.openai.api.OpenAiApi.builder()
                .baseUrl(endpoint.getScheme() + "://" + endpoint.getRawAuthority())
                .completionsPath(path)
                .apiKey(properties.apiKey())
                .restClientBuilder(client.mutate()).webClientBuilder(streamWebClient()).build();
        var model = org.springframework.ai.openai.OpenAiChatModel.builder()
                .openAiApi(api).defaultOptions(options)
                .retryTemplate(org.springframework.retry.support.RetryTemplate.builder().maxAttempts(1).build())
                .build();
        return org.springframework.ai.chat.client.ChatClient.builder(model)
                .defaultSystem(systemPrompt).build();
    }

    public reactor.core.publisher.Flux<String> stream(String message, List<ConversationService.Turn> history) {
        return reactor.core.publisher.Flux.defer(() -> {
            if (properties.apiKey() == null || properties.apiKey().isBlank())
                return reactor.core.publisher.Flux.error(new ChatFailure(HttpStatus.SERVICE_UNAVAILABLE,"MODEL_NOT_CONFIGURED","模型服务尚未配置"));
            List<org.springframework.ai.chat.messages.Message> messages = new ArrayList<>();
            for (var turn : history) {
                messages.add(new org.springframework.ai.chat.messages.UserMessage(turn.user()));
                messages.add(new org.springframework.ai.chat.messages.AssistantMessage(turn.assistant()));
            }
            messages.add(new org.springframework.ai.chat.messages.UserMessage(message));
            return buildChatClient().prompt().messages(messages).stream().content()
                    .timeout(java.time.Duration.ofMillis(properties.readTimeoutMs()));
        });
    }

    public record ChatResult(String reply, String model, Usage usage, String finishReason) {}
    public record Usage(@JsonProperty("prompt_tokens") Integer promptTokens,
                        @JsonProperty("completion_tokens") Integer completionTokens,
                        @JsonProperty("total_tokens") Integer totalTokens) {}
    private record ModelResponse(String model, List<Choice> choices, Usage usage) {}
    private record Choice(Message message, @JsonProperty("finish_reason") String finishReason) {}
    private record Message(String content) {}

    public static class ChatFailure extends RuntimeException {
        public final HttpStatus status;
        public final String code;
        public ChatFailure(HttpStatus status, String code, String message) {
            super(message); this.status = status; this.code = code;
        }
    }
}
