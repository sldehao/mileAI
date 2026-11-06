package com.example.chat.knowledge.rag;

import com.example.chat.knowledge.vector.PgVectorRepository;
import com.example.chat.service.LargeModelClient.ChatFailure;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.sql.SQLException;
import static org.springframework.http.HttpStatus.*;

/**
 * RAG 接口：提供知识问答和引用片段查询，阻塞工作交给专用调度器。
 */
@RestController
@ConditionalOnProperty(name="faq.vector.enabled",havingValue="true")
public class RagController {
    public record Request(@NotBlank @Size(max=500) String message) {}
    private final RagService service;
    private final PgVectorRepository repository;
    public RagController(RagService service,PgVectorRepository repository) {this.service=service;this.repository=repository;}
    @PostMapping("/api/chat/rag")
    public Mono<RagService.Answer> chat(@Valid @RequestBody Request request) {
        return execute(() -> service.answer(request.message()));
    }
    @GetMapping("/api/knowledge/chunks/{chunkId}")
    public Mono<PgVectorRepository.Source> source(@PathVariable String chunkId) {
        return execute(() -> {
            if(!chunkId.matches("[a-f0-9]{64}")) throw new ChatFailure(BAD_REQUEST,"INVALID_CHUNK_ID","片段 ID 格式无效");
            return repository.findSource(chunkId).orElseThrow(() -> new ChatFailure(NOT_FOUND,"SOURCE_NOT_FOUND","来源不存在或已被新版文档替换"));
        });
    }
    private <T> Mono<T> execute(java.util.concurrent.Callable<T> action) {
        return Mono.fromCallable(action).subscribeOn(Schedulers.boundedElastic()).onErrorMap(SQLException.class, ex -> {
            if("FV001".equals(ex.getSQLState())) return new ChatFailure(CONFLICT,"VECTOR_CONFIG_MISMATCH","向量配置不一致，请检查所连接的知识库");
            return new ChatFailure(SERVICE_UNAVAILABLE,"VECTOR_STORE_UNAVAILABLE","知识库暂时不可用，请稍后重试");
        });
    }
}
