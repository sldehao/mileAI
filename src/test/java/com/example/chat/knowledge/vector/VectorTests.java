package com.example.chat.knowledge.vector;

import com.example.chat.controller.ApiExceptionHandler;
import com.example.chat.knowledge.DocumentImporter;
import com.example.chat.knowledge.FaqManagementService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.reactive.server.WebTestClient;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VectorTests {
    @TempDir Path directory;
    final ObjectMapper mapper=new ObjectMapper();
    final VectorSettings settings=new VectorSettings(true,"jdbc:postgresql://localhost/test","test","","http://localhost/embeddings","test","test-model",2);
    @Test void validatesAndReordersEmbeddingResponse() throws Exception {
        var client=new EmbeddingClient(settings,mapper);
        var result=client.decode("{\"data\":[{\"index\":1,\"embedding\":[0,1]},{\"index\":0,\"embedding\":[1,0]}]}",2);
        assertArrayEquals(new float[]{1,0},result.get(0));
        assertThrows(IllegalArgumentException.class,()->client.decode("{\"data\":[{\"index\":0,\"embedding\":[1]}]}",1));
        assertThrows(IllegalArgumentException.class,()->client.decode("{\"data\":[{\"index\":0,\"embedding\":[0,0]}]}",1));
        assertThrows(IllegalArgumentException.class,()->client.decode("{\"data\":[{\"index\":0,\"embedding\":[1,0]},{\"index\":0,\"embedding\":[1,0]}]}",2));
    }
    @Test void rejectsInvalidVectors() {
        assertThrows(IllegalArgumentException.class,()->PgVectorRepository.literal(new float[]{Float.NaN,1},2));
        assertThrows(IllegalArgumentException.class,()->PgVectorRepository.literal(new float[]{1},2));
        assertThrows(IllegalArgumentException.class,()->PgVectorRepository.literal(new float[]{0,0},2));
    }
    @Test void indexesImportedReportAndReturnsSearchMetadata() throws Exception {
        var embed=mock(EmbeddingClient.class);var repo=mock(PgVectorRepository.class);
        var report=new DocumentImporter(600,80).parse("sample.md","## 如何退货\n打开订单申请售后。");
        mapper.writeValue(directory.resolve(report.documentId()+"-600-80.json").toFile(),report);
        when(embed.embed(anyList())).thenReturn(List.of(new float[]{1,0}));
        when(repo.search(any(),eq(3),eq(0.0))).thenReturn(List.of(new PgVectorRepository.Hit("chunk","faq","sample.md","如何退货","打开订单申请售后。",0.9)));
        var client=client(embed,repo);
        client.post().uri("/api/knowledge/index").bodyValue(new KnowledgeVectorController.IndexRequest(report.documentId(),600,80))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$.indexedChunks").isEqualTo(1);
        verify(repo).replace(eq(report),anyList());
        verify(embed).embed(List.of("问题：如何退货\n答案：打开订单申请售后。"));
        client.post().uri("/api/knowledge/search").bodyValue(new KnowledgeVectorController.SearchRequest("不想要了怎么退",3,0))
                .exchange().expectStatus().isOk().expectBody().jsonPath("$[0].source").isEqualTo("sample.md");
    }
    @Test void validatesRequestsAndFailsBeforeEmbeddingOnDatabaseError() throws Exception {
        var embed=mock(EmbeddingClient.class);var repo=mock(PgVectorRepository.class);var client=client(embed,repo);
        client.post().uri("/api/knowledge/index").bodyValue(new KnowledgeVectorController.IndexRequest("../secret",600,80)).exchange().expectStatus().isBadRequest();
        client.post().uri("/api/knowledge/search").bodyValue(new KnowledgeVectorController.SearchRequest(" ",30,0)).exchange().expectStatus().isBadRequest();
        client.post().uri("/api/knowledge/index").bodyValue(new KnowledgeVectorController.IndexRequest("a".repeat(64),600,80)).exchange().expectStatus().isNotFound();
        doThrow(new java.sql.SQLException("private connection details")).when(repo).checkReady();
        client.post().uri("/api/knowledge/search").bodyValue(new KnowledgeVectorController.SearchRequest("退货",3,0))
                .exchange().expectStatus().isEqualTo(503).expectBody().jsonPath("$.code").isEqualTo("VECTOR_STORE_UNAVAILABLE");
        verifyNoInteractions(embed);
    }
    @Test void reportsQuotaExhaustionWithoutExposingProviderBody() throws Exception {
        var server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/embeddings", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body="{\"error\":{\"type\":\"insufficient_quota\",\"code\":\"credit_balance_exhausted\",\"message\":\"private provider details\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(429,body.length);
            try(var out=exchange.getResponseBody()) {out.write(body);}
        });
        server.start();
        try {
            var config=new VectorSettings(true,settings.jdbcUrl(),"test","", "http://127.0.0.1:"+server.getAddress().getPort()+"/embeddings","test","test-model",2);
            var failure=assertThrows(com.example.chat.service.LargeModelClient.ChatFailure.class,
                    () -> new EmbeddingClient(config,mapper).embed(List.of("test")));
            assertEquals("EMBEDDING_QUOTA_EXHAUSTED",failure.code);
            assertFalse(failure.getMessage().contains("private provider details"));
        } finally {server.stop(0);}
    }
    @Test void indexModeIsExplicitAndChangesVectorSpaceSignature() {
        var report=new DocumentImporter(300,40).parse("faq.md","## 如何退货\n提交售后申请。");
        var chunk=report.chunks().get(0);
        var question=new VectorSettings(true,settings.jdbcUrl(),"test","",settings.embeddingUrl(),"local","test-model",2,"question");
        assertEquals("如何退货",question.indexText(chunk));
        assertEquals("问题：如何退货\n答案：提交售后申请。",settings.indexText(chunk));
        assertNotEquals(settings.signature(),question.signature());
    }
    @Test void managesFaqsAndReplacesVectors(@TempDir Path managedDirectory) throws Exception {
        var embed=mock(EmbeddingClient.class);var repo=mock(PgVectorRepository.class);
        when(embed.embed(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).stream().map(text -> new float[]{1,0}).toList());
        var service=new FaqManagementService(managedDirectory.toString(),mapper,embed,repo,settings);
        var created=service.create("manual.md","如何退款","在订单页申请退款。",600,80);
        var first=service.list(1,10,"退款");
        assertEquals(1,first.total());assertEquals(created.faqId(),first.items().get(0).faqId());
        var updated=service.update(created.documentId(),600,80,created.faqId(),"如何退款","提交申请后等待审核。");
        assertNotEquals(created.documentId(),updated.documentId());
        assertEquals("提交申请后等待审核。",service.list(1,10,"审核").items().get(0).answer());
        service.delete(updated.documentId(),600,80,updated.faqId());
        assertEquals(0,service.list(1,10,"").total());verify(repo,atLeastOnce()).replace(any(),anyList());verify(repo).deleteBySource("manual.md");
    }
    @Test void appendsFaqsFromTheSameSourceBeforeReplacingVectors(@TempDir Path managedDirectory) throws Exception {
        var embed=mock(EmbeddingClient.class);var repo=mock(PgVectorRepository.class);
        when(embed.embed(anyList())).thenAnswer(invocation -> ((List<?>) invocation.getArgument(0)).stream().map(text -> new float[]{1,0}).toList());
        var service=new FaqManagementService(managedDirectory.toString(),mapper,embed,repo,settings);
        service.create("manual.md","如何退款","在订单页申请退款。",600,80);
        service.create("manual.md","退款多久到账","审核通过后原路退回。",600,80);
        assertEquals(2,service.list(1,10,"manual").total());
        List<Path> reports;
        try(var files=Files.list(managedDirectory)) {reports=files.filter(path -> path.getFileName().toString().endsWith(".json")).toList();}
        assertEquals(1,reports.size());
        assertEquals(2,mapper.readValue(reports.get(0).toFile(),DocumentImporter.Report.class).faqs().size());
    }
    WebTestClient client(EmbeddingClient embed,PgVectorRepository repo) {
        return WebTestClient.bindToController(new KnowledgeVectorController(directory.toString(),embed,repo,mapper,settings))
                .controllerAdvice(new ApiExceptionHandler()).build();
    }
}
