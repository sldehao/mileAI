package com.example.chat.knowledge;

import com.example.chat.controller.ApiExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.BodyInserters;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class DocumentImportControllerTests {
    @TempDir Path directory;
    @Test void importsBothFormatsThroughHttpAndPersistsReports() throws Exception {
        var client=WebTestClient.bindToController(new DocumentImportController(new ObjectMapper(),600,80,directory.toString()))
                .controllerAdvice(new ApiExceptionHandler()).build();
        for (String name : new String[]{"faq-demo.md","faq-demo.txt"}) {
            byte[] bytes=getClass().getResourceAsStream("/faq/"+name).readAllBytes();
            var body=new MultipartBodyBuilder();
            body.part("file",new ByteArrayResource(bytes){@Override public String getFilename(){return name;}});
            client.post().uri("/api/knowledge/import").body(BodyInserters.fromMultipartData(body.build()))
                    .exchange().expectStatus().isOk().expectBody()
                    .jsonPath("$.faqCount").isEqualTo(18)
                    .jsonPath("$.parameters.chunkSize").isEqualTo(600)
                    .jsonPath("$.parameters.overlap").isEqualTo(80);
        }
        try (var files=Files.list(directory)) {assertEquals(2,files.count());}
        try (var files=Files.list(directory)) {
            for(var path:files.toList()) assertEquals(18,new ObjectMapper().readTree(path.toFile()).get("faqCount").asInt());
        }
    }
}
