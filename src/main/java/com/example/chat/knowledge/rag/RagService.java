package com.example.chat.knowledge.rag;

import com.example.chat.knowledge.vector.*;
import com.example.chat.service.LargeModelClient;
import com.fasterxml.jackson.databind.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.sql.SQLException;

@Service
@ConditionalOnProperty(name="faq.vector.enabled",havingValue="true")
public class RagService {
    public record Citation(int number,String documentId,String chunkId,String faqId,String source,String quote,double score,String url) {}
    public record Answer(boolean answered,String answer,String reason,List<Citation> citations) {}
    public static final String NO_ANSWER="当前知识库没有足够的信息回答这个问题，请补充问题细节或联系人工客服。";
    private final EmbeddingClient embeddings;
    private final PgVectorRepository repository;
    private final LargeModelClient model;
    private final ObjectMapper mapper;
    private final String instructions;
    private final int topK,contextBytes;
    private final double minScore;
    public RagService(EmbeddingClient embeddings,PgVectorRepository repository,LargeModelClient model,ObjectMapper mapper,
            @Value("classpath:prompts/rag-system.txt") Resource prompt,
            @Value("${faq.rag.top-k:5}") int topK,
            @Value("${faq.rag.min-score:0.45}") double minScore,
            @Value("${faq.rag.context-bytes:12000}") int contextBytes) throws java.io.IOException {
        if(topK<1 || topK>20 || !Double.isFinite(minScore) || minScore<0 || minScore>1 || contextBytes<1000 || contextBytes>32000)
            throw new IllegalArgumentException("RAG 参数无效");
        this.embeddings=embeddings;this.repository=repository;this.model=model;this.mapper=mapper;
        this.instructions=prompt.getContentAsString(StandardCharsets.UTF_8);this.topK=topK;this.minScore=minScore;this.contextBytes=contextBytes;
    }
    public Answer answer(String question) throws Exception {
        repository.checkReady();
        var found=repository.search(embeddings.embed(List.of(question)).get(0),topK,minScore);
        Map<String,PgVectorRepository.Hit> allowed=new LinkedHashMap<>();
        List<Map<String,String>> evidence=new ArrayList<>();
        int used=0;
        for(var hit:found) {
            if(hit.documentId()==null || hit.text()==null || hit.text().isBlank() || allowed.containsKey(hit.chunkId())) continue;
            var entry=Map.of("chunkId",hit.chunkId(),"question",hit.question(),"text",hit.text());
            int bytes=mapper.writeValueAsBytes(entry).length;
            if(used+bytes>contextBytes) continue; // Keep whole chunks and their conditions; never truncate evidence.
            used+=bytes;allowed.put(hit.chunkId(),hit);evidence.add(entry);
        }
        if(allowed.isEmpty()) return noAnswer("NO_RELEVANT_KNOWLEDGE");
        String input=mapper.writeValueAsString(Map.of("question",question,"evidence",evidence));
        var response=model.groundedChat(instructions,input);
        if(response==null || response.reply()==null || !"stop".equalsIgnoreCase(response.finishReason())) return noAnswer("UNVERIFIED_MODEL_OUTPUT");
        JsonNode selection;
        try {selection=mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response.reply());}
        catch(java.io.IOException ex) {return noAnswer("UNVERIFIED_MODEL_OUTPUT");}
        if(selection==null || !selection.isObject() || !selection.path("answerable").isBoolean()) return noAnswer("UNVERIFIED_MODEL_OUTPUT");
        if(!selection.get("answerable").booleanValue()) return noAnswer("INSUFFICIENT_EVIDENCE");
        var ids=selection.path("chunkIds");
        if(!ids.isArray() || ids.isEmpty() || ids.size()>3) return noAnswer("UNVERIFIED_MODEL_OUTPUT");
        List<Citation> citations=new ArrayList<>();
        Set<String> seen=new HashSet<>();
        for(var id:ids) {
            if(!id.isTextual() || !allowed.containsKey(id.textValue()) || !seen.add(id.textValue())) return noAnswer("UNVERIFIED_MODEL_OUTPUT");
            var hit=allowed.get(id.textValue());
            citations.add(new Citation(citations.size()+1,hit.documentId(),hit.chunkId(),hit.faqId(),hit.source(),hit.text(),hit.score(),"/api/knowledge/chunks/"+hit.chunkId()));
        }
        // Return only stored evidence, never free-form model claims or model-supplied source metadata.
        String answer=citations.stream().map(c -> c.quote()+" ["+c.number()+"]").collect(java.util.stream.Collectors.joining("\n\n"));
        return new Answer(true,answer,"SUPPORTED_BY_KNOWLEDGE",List.copyOf(citations));
    }
    private Answer noAnswer(String reason) {return new Answer(false,NO_ANSWER,reason,List.of());}
}
