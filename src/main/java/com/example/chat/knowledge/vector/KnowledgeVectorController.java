package com.example.chat.knowledge.vector;

import com.example.chat.knowledge.DocumentImporter;
import com.example.chat.service.LargeModelClient.ChatFailure;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.nio.file.*;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.Semaphore;
import static org.springframework.http.HttpStatus.*;

/**
 * 知识向量接口：读取导入报告进行向量化入库，并提供 Top-K 检索。
 */
@RestController
@ConditionalOnProperty(name="faq.vector.enabled",havingValue="true")
public class KnowledgeVectorController {
    /**
     * 向量入库参数：用文档编号及分块参数定位已保存的导入报告。
     */
    public record IndexRequest(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String documentId,
    /**
     * 检索参数：query 为问题，topK 为返回上限，minScore 为相似度过滤阈值。
     */
            @Min(100) @Max(4000) int chunkSize,@Min(0) @Max(3999) int overlap) {}
    public record SearchRequest(@NotBlank @Size(max=2000) String query,@Min(1) @Max(20) int topK,
    /**
     * 入库结果：返回写入数量、向量模型及维度。
     */
            @DecimalMin("-1.0") @DecimalMax("1.0") double minScore) {}
    public record IndexResult(String documentId,int indexedChunks,String model,int dimensions) {}
    private final Path directory;
    private final EmbeddingClient embeddings;
    private final PgVectorRepository repository;
    private final ObjectMapper mapper;
    private final VectorSettings settings;
    private final Semaphore permits=new Semaphore(4);
    public KnowledgeVectorController(@Value("${faq.import.directory:./data/faq-imports}") String directory,
            EmbeddingClient embeddings,PgVectorRepository repository,ObjectMapper mapper,VectorSettings settings) {
        this.directory=Path.of(directory);this.embeddings=embeddings;this.repository=repository;this.mapper=mapper;this.settings=settings;
    }
    @PostMapping("/api/knowledge/index")
    public Mono<IndexResult> index(@Valid @RequestBody IndexRequest request) {
        return execute(() -> {
            if(request.overlap()>=request.chunkSize()) throw new ChatFailure(BAD_REQUEST,"INVALID_INPUT","overlap 必须小于 chunkSize");
            Path file=directory.resolve(request.documentId()+"-"+request.chunkSize()+"-"+request.overlap()+".json");
            if(!Files.isRegularFile(file)) throw new ChatFailure(NOT_FOUND,"DOCUMENT_NOT_FOUND","请先上传文档，并使用导入响应中的 ID 和分块参数");
            var report=mapper.readValue(file.toFile(),DocumentImporter.Report.class);
            if(!request.documentId().equals(report.documentId()) || report.chunks().isEmpty())
                throw new ChatFailure(BAD_REQUEST,"INVALID_REPORT","导入报告无效");
            repository.checkReady(); // Fail before spending embedding tokens if the DB is unavailable.
            List<float[]> vectors=new ArrayList<>();
            var chunks=report.chunks();
            for(int offset=0;offset<chunks.size();offset+=16) {
                var texts=chunks.subList(offset,Math.min(offset+16,chunks.size())).stream()
                        .map(settings::indexText).toList();
                vectors.addAll(embeddings.embed(texts));
            }
            repository.replace(report,vectors);
            return new IndexResult(report.documentId(),vectors.size(),settings.model(),settings.dimensions());
        });
    }
    @PostMapping("/api/knowledge/search")
    public Mono<List<PgVectorRepository.Hit>> search(@Valid @RequestBody SearchRequest request) {
        return execute(() -> {
            repository.checkReady();
            return repository.search(embeddings.embed(List.of(request.query())).get(0),request.topK(),request.minScore());
        });
    }
    private <T> Mono<T> execute(java.util.concurrent.Callable<T> action) {
        return Mono.fromCallable(() -> {
            if(!permits.tryAcquire()) throw new ChatFailure(TOO_MANY_REQUESTS,"KNOWLEDGE_BUSY","知识库任务繁忙，请稍后再试");
            try {return action.call();} finally {permits.release();}
        }).subscribeOn(Schedulers.boundedElastic()).onErrorMap(SQLException.class, ex -> {
            if("FV001".equals(ex.getSQLState())) return new ChatFailure(CONFLICT,"VECTOR_CONFIG_MISMATCH","模型、地址或维度已变化，请使用新数据库重新建库");
            return new ChatFailure(SERVICE_UNAVAILABLE,"VECTOR_STORE_UNAVAILABLE","向量数据库不可用，请检查连接、权限和 pgvector 扩展");
        });
    }
}
