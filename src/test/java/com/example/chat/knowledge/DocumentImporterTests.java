package com.example.chat.knowledge;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class DocumentImporterTests {
    @Test void imports36FaqsAndWritesAcceptanceReports() throws Exception {
        var importer=new DocumentImporter(600,80);
        int count=0;
        for(String name:new String[]{"faq-demo.md","faq-demo.txt"}) {
            String input=new String(getClass().getResourceAsStream("/faq/"+name).readAllBytes(),StandardCharsets.UTF_8);
            var report=importer.parse(name,input);
            assertEquals(18,report.faqCount());
            count+=report.faqCount();
            for(var chunk:report.chunks()) {
                assertFalse(chunk.text().isBlank());
                assertTrue(chunk.text().codePointCount(0,chunk.text().length())<=600);
            }
            Path output=Path.of("target/import-acceptance");Files.createDirectories(output);
            new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(output.resolve(name+".json").toFile(),report);
        }
        assertEquals(36,count);
    }
    @Test void unicodeOverlapAndCoverageAreExact() {
        String answer="中文😀".repeat(500);
        var report=new DocumentImporter(100,20).parse("long.txt","Q: 测试\nA: "+answer);
        var chunks=report.chunks();
        assertTrue(chunks.size()>1);
        StringBuilder rebuilt=new StringBuilder(chunks.get(0).text());
        for(int i=1;i<chunks.size();i++) {
            var prev=chunks.get(i-1);var curr=chunks.get(i);
            assertEquals(20,prev.end()-curr.start());
            rebuilt.append(curr.text().substring(curr.text().offsetByCodePoints(0,20)));
        }
        assertEquals(answer,rebuilt.toString());
    }
    @Test void cleansAndRedactsBeforeReturning() {
        var report=new DocumentImporter(600,80).parse("a.md",
            "\uFEFF## 联系\r\n<!-- ignore -->\r\n<script>alert(1)</script>\r\n[帮助](https://example.com) a@example.com 13812345678 sk-demo0123456789");
        assertEquals(3,report.redactions());
        String answer=report.faqs().get(0).answer();
        assertFalse(answer.contains("example.com"));assertFalse(answer.contains("alert"));
        assertTrue(answer.contains("帮助"));
    }
    @Test void idsAreStableAndChangeWithParameters() {
        var a=new DocumentImporter(600,80).parse("a.txt","Q: 问题\nA: 答案");
        var b=new DocumentImporter(600,80).parse("a.txt","Q: 问题\nA: 答案");
        var c=new DocumentImporter(300,40).parse("a.txt","Q: 问题\nA: 答案");
        assertEquals(a,b);assertNotEquals(a.chunks().get(0).id(),c.chunks().get(0).id());
    }
    @Test void rejectsBadInput() {
        assertThrows(IllegalArgumentException.class,()->new DocumentImporter(100,100));
        assertThrows(IllegalArgumentException.class,()->new DocumentImporter(600,80).parse("a.pdf","x"));
        assertThrows(IllegalArgumentException.class,()->new DocumentImporter(600,80).parse("a.txt"," "));
        assertThrows(IllegalArgumentException.class,()->new DocumentImporter(600,80).parse("a.txt","Q: no answer"));
    }
}
