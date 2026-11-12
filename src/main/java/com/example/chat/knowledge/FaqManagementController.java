package com.example.chat.knowledge;

import com.example.chat.service.LargeModelClient.ChatFailure;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.util.NoSuchElementException;

/** 人工客服 FAQ 管理接口：列表、分页、创建、修改和删除均会保持向量库同步。 */
@RestController
@ConditionalOnProperty(name="faq.vector.enabled",havingValue="true")
@RequestMapping("/api/knowledge/faqs")
public class FaqManagementController {
    public record Write(@NotBlank @Pattern(regexp="[^/\\\\]{1,200}\\.(?i:md|txt)") String source,@NotBlank @Size(max=500) String question,@NotBlank @Size(max=8000) String answer,@Min(100) @Max(4000) int chunkSize,@Min(0) @Max(3999) int overlap) {}
    public record Update(@NotBlank @Pattern(regexp="[a-f0-9]{64}") String documentId,@NotBlank @Pattern(regexp="[a-f0-9]{64}") String faqId,@NotBlank @Size(max=500) String question,@NotBlank @Size(max=8000) String answer,@Min(100) @Max(4000) int chunkSize,@Min(0) @Max(3999) int overlap) {}
    private final FaqManagementService service;
    public FaqManagementController(@Value("${faq.import.directory:./data/faq-imports}") String directory,com.fasterxml.jackson.databind.ObjectMapper mapper,com.example.chat.knowledge.vector.EmbeddingClient embeddings,com.example.chat.knowledge.vector.PgVectorRepository repository,com.example.chat.knowledge.vector.VectorSettings settings) {this.service=new FaqManagementService(directory,mapper,embeddings,repository,settings);}
    @GetMapping public Mono<FaqManagementService.Page> list(@RequestParam(defaultValue="1") @Min(1) int page,@RequestParam(defaultValue="10") @Min(1) @Max(100) int size,@RequestParam(defaultValue="") @Size(max=200) String keyword) {return work(()->service.list(page,size,keyword));}
    @PostMapping public Mono<FaqManagementService.Item> create(@Valid @RequestBody Write request) {return work(()->{validate(request.chunkSize(),request.overlap());return service.create(request.source(),request.question(),request.answer(),request.chunkSize(),request.overlap());});}
    @PutMapping("/{faqId}") public Mono<FaqManagementService.Item> update(@PathVariable @Pattern(regexp="[a-f0-9]{64}") String faqId,@Valid @RequestBody Update request) {return work(()->{if(!faqId.equals(request.faqId()))throw new ChatFailure(HttpStatus.BAD_REQUEST,"INVALID_INPUT","FAQ 编号不一致");validate(request.chunkSize(),request.overlap());return service.update(request.documentId(),request.chunkSize(),request.overlap(),faqId,request.question(),request.answer());});}
    @DeleteMapping("/{faqId}") public Mono<Void> delete(@PathVariable @Pattern(regexp="[a-f0-9]{64}") String faqId,@RequestParam @Pattern(regexp="[a-f0-9]{64}") String documentId,@RequestParam @Min(100) @Max(4000) int chunkSize,@RequestParam @Min(0) @Max(3999) int overlap) {return work(()->{validate(chunkSize,overlap);service.delete(documentId,chunkSize,overlap,faqId);return true;}).then();}
    private void validate(int size,int overlap) {if(overlap>=size)throw new ChatFailure(HttpStatus.BAD_REQUEST,"INVALID_INPUT","overlap 必须小于 chunkSize");}
    private <T> Mono<T> work(java.util.concurrent.Callable<T> action) {return Mono.fromCallable(action).subscribeOn(Schedulers.boundedElastic()).onErrorMap(NoSuchElementException.class,error->new ChatFailure(HttpStatus.NOT_FOUND,"FAQ_NOT_FOUND",error.getMessage())).onErrorMap(IllegalArgumentException.class,error->new ChatFailure(HttpStatus.BAD_REQUEST,"INVALID_INPUT",error.getMessage()));}
}
