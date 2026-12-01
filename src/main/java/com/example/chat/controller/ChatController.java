package com.example.chat.controller;

import com.example.chat.service.ConversationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

/**
 * 普通聊天接口：提供完整回复和 SSE 流式回复，历史管理交给会话服务。
 */
@RestController
public class ChatController {
    private final ConversationService client;
    public ChatController(ConversationService client) { this.client = client; }
    /**
     * 接收普通聊天请求，等待模型完整回答后返回；历史保存由会话服务负责。
     */
    @PostMapping("/api/chat")
    public reactor.core.publisher.Mono<ConversationService.Result> chat(@Valid @RequestBody ChatInput input) {
        return reactor.core.publisher.Mono.fromCallable(() -> client.chat(input.conversationId(), input.message()))
                .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
    }
    /**
     * 接收流式聊天请求，通过 SSE 依次返回开始、文本片段、结束或错误事件。
     */
    @PostMapping(value="/api/chat/stream", produces="text/event-stream")
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<ConversationService.StreamEvent>> stream(
            @Valid @RequestBody ChatInput input) {
        return client.stream(input.conversationId(),input.message());
    }
    /** IM 客户端事件协议：文本分片、完成、错误；完整回复由会话服务在 end 前持久化。 */
    @PostMapping(value="/api/chat/events", produces="text/event-stream")
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<ConversationService.StreamEvent>> events(
            @Valid @RequestBody ChatInput input) {
        return client.stream(input.conversationId(),input.message())
                .filter(event -> !"start".equals(event.event()))
                .map(event -> org.springframework.http.codec.ServerSentEvent.<ConversationService.StreamEvent>builder(event.data())
                        .event("delta".equals(event.event()) ? "chunk" : "done".equals(event.event()) ? "end" : event.event()).build());
    }
    /**
     * 聊天输入参数。
     *
     * @param conversationId 会话编号；为空时创建新会话，有值时复用历史。它不是用户身份凭据。
     * @param message 本次用户问题，不能为空，最多 8000 个字符。
     */
    public record ChatInput(
            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "conversationId 格式无效") String conversationId,
            @NotBlank(message = "message 不能为空")
            @Size(max = 8000, message = "message 不能超过 8000 个字符") String message) {}
}
