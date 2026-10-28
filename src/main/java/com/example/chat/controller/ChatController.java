package com.example.chat.controller;

import com.example.chat.service.ConversationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
public class ChatController {
    private final ConversationService client;
    public ChatController(ConversationService client) { this.client = client; }

    @PostMapping("/api/chat")
    public reactor.core.publisher.Mono<ConversationService.Result> chat(@Valid @RequestBody ChatInput input) {
        return reactor.core.publisher.Mono.fromCallable(() -> client.chat(input.conversationId(), input.message()))
                .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
    }

    @PostMapping(value="/api/chat/stream", produces="text/event-stream")
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<ConversationService.StreamEvent>> stream(
            @Valid @RequestBody ChatInput input) {
        return client.stream(input.conversationId(),input.message());
    }

    public record ChatInput(
            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "conversationId 格式无效") String conversationId,
            @NotBlank(message = "message 不能为空")
            @Size(max = 8000, message = "message 不能超过 8000 个字符") String message) {}
}
