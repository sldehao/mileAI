package com.example.chat.knowledge;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.*;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import static com.example.chat.service.LargeModelClient.ChatFailure;
/**
 *  文档导入控制器
 */
@RestController
public class DocumentImportController {
    private final DocumentImporter importer;
    private final ObjectMapper mapper;
    private final Path directory;
    public DocumentImportController(ObjectMapper mapper,
            @Value("${faq.import.chunk-size:600}") int size,
            @Value("${faq.import.overlap:80}") int overlap,
            @Value("${faq.import.directory:./data/faq-imports}") String directory) {
        this.importer=new DocumentImporter(size,overlap);
        this.mapper=mapper;this.directory=Path.of(directory);
    }
    /**
     *  上传文件
     * @param file  文件
     *
     */
    @PostMapping(value="/api/knowledge/import",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Mono<DocumentImporter.Report> upload(@RequestPart("file") FilePart file) {
        return DataBufferUtils.join(file.content(),1024*1024)
                .switchIfEmpty(Mono.error(new ChatFailure(HttpStatus.BAD_REQUEST,"EMPTY_DOCUMENT","文件为空")))
                .map(buffer -> {
                    try {
                        byte[] bytes=new byte[buffer.readableByteCount()];buffer.read(bytes);return bytes;
                    } finally {DataBufferUtils.release(buffer);}
                })
                .flatMap(bytes -> Mono.fromCallable(() -> {
                    String content=StandardCharsets.UTF_8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
                    var report=importer.parse(file.filename(),content);
                    Files.createDirectories(directory);
                    Path temporary=Files.createTempFile(directory,"import-",".tmp");
                    try {
                        mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(),report);
                        String name=report.documentId()+"-"+report.parameters().chunkSize()+"-"+report.parameters().overlap()+".json";
                        Files.move(temporary,directory.resolve(name),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                    } finally {Files.deleteIfExists(temporary);}
                    return report;
                }).subscribeOn(Schedulers.boundedElastic()))
                .onErrorMap(DataBufferLimitException.class,ex -> new ChatFailure(HttpStatus.PAYLOAD_TOO_LARGE,"DOCUMENT_TOO_LARGE","文档不能超过 1 MiB"))
                .onErrorMap(CharacterCodingException.class,ex -> new ChatFailure(HttpStatus.BAD_REQUEST,"INVALID_ENCODING","请上传 UTF-8 文本文件"))
                .onErrorMap(IllegalArgumentException.class,ex -> new ChatFailure(HttpStatus.BAD_REQUEST,"INVALID_DOCUMENT",ex.getMessage()));
    }
}
