package com.example.chat.knowledge.vector;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 向量库与 Embedding 配置；模型、维度和文本模式共同决定向量空间。
 */
@ConfigurationProperties("faq.vector")
public record VectorSettings(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("jdbc:postgresql://localhost:5433/faq") String jdbcUrl,
        @DefaultValue("faq") String username,
        @DefaultValue("") String password,
        @DefaultValue("https://api.openai.com/v1/embeddings") String embeddingUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("text-embedding-3-small") String model,
        @DefaultValue("1536") int dimensions,
        @DefaultValue("question-answer") String textMode) {
    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public VectorSettings {
        if (!java.util.Set.of("question", "question-answer").contains(textMode)) throw new IllegalArgumentException("不支持的索引文本模式");
        if (dimensions < 1 || dimensions > 2000) throw new IllegalArgumentException("向量维度必须为 1–2000");
    }
    public VectorSettings(boolean enabled,String jdbcUrl,String username,String password,String embeddingUrl,String apiKey,String model,int dimensions) {
        this(enabled,jdbcUrl,username,password,embeddingUrl,apiKey,model,dimensions,"question-answer");
    }
    /** 将分块转换为当前向量模型实际使用的索引文本。 */
    public String indexText(com.example.chat.knowledge.DocumentImporter.Chunk chunk) {
        return textMode.equals("question") ? chunk.question() : "问题："+chunk.question()+"\n答案："+chunk.text();
    }
    String signature() { return embeddingUrl + "|" + model + "|" + dimensions + "|" + textMode + "-v1"; }
}
