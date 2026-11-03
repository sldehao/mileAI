package com.example.chat.knowledge.vector;

import com.example.chat.knowledge.DocumentImporter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Use a dedicated, empty database: this test stores a two-dimensional fixture. */
@EnabledIfEnvironmentVariable(named="PGVECTOR_TEST_URL",matches=".+")
class PgVectorIntegrationTests {
    @Test void postgresRanksVectorsAndReplacesDuplicateSourcesAtomically() throws Exception {
        var config=new VectorSettings(true,System.getenv("PGVECTOR_TEST_URL"),System.getenv().getOrDefault("FAQ_VECTOR_USERNAME","faq"),
                System.getenv().getOrDefault("FAQ_VECTOR_PASSWORD",""),"http://test.invalid/embeddings","test","fixture",2);
        var repo=new PgVectorRepository(config);
        var importer=new DocumentImporter(600,80);
        var report=importer.parse("integration-test.txt","Q: 退货\nA: 申请售后\nQ: 发票\nA: 申请开票");
        repo.replace(report,List.of(new float[]{1,0},new float[]{0,1}));
        repo.replace(report,List.of(new float[]{1,0},new float[]{0,1}));
        var hits=repo.search(new float[]{1,0.01f},2,-1);
        assertEquals(2,hits.size());assertEquals("退货",hits.get(0).question());
        assertTrue(hits.get(0).score()>hits.get(1).score());
        assertEquals(report.documentId(),hits.get(0).documentId());
        var source=repo.findSource(hits.get(0).chunkId()).orElseThrow();
        assertEquals(report.documentId(),source.documentId());
        assertEquals(hits.get(0).text(),source.text());
        assertTrue(repo.findSource("missing").isEmpty());
        assertEquals(1,repo.search(new float[]{1,0},2,0.9).size());
        var replacement=importer.parse("integration-test.txt","Q: 新内容\nA: 新答案");
        repo.replace(replacement,List.of(new float[]{1,0}));
        assertEquals(1,repo.search(new float[]{1,0},20,-1).size());
        assertThrows(IllegalArgumentException.class,()->repo.replace(replacement,List.of(new float[]{0,0})));
        assertEquals("新内容",repo.search(new float[]{1,0},1,-1).get(0).question());
        var changed=new VectorSettings(true,config.jdbcUrl(),config.username(),config.password(),config.embeddingUrl(),"test","another-model",2);
        assertEquals("FV001",assertThrows(java.sql.SQLException.class,()->new PgVectorRepository(changed).checkReady()).getSQLState());
    }
}
