package com.example.chat.knowledge.vector;

import com.example.chat.knowledge.DocumentImporter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;
import java.sql.*;
import java.util.*;

/**
 * pgvector 数据访问层：负责知识向量入库、相似度检索和引用来源查询。
 */
@Repository
@ConditionalOnProperty(name="faq.vector.enabled",havingValue="true")
public class PgVectorRepository {
    /**
     * 检索命中片段：包含文本、来源及相似度；分数不是答案正确的概率。
     */
    public record Hit(String chunkId,String faqId,String source,String question,String text,double score,String documentId) {
        public Hit(String chunkId,String faqId,String source,String question,String text,double score) {
            this(chunkId,faqId,source,question,text,score,null);
        }
    }
    /**
     * 原始片段详情：用于核对引用来源，不由模型自行生成。
     */
    public record Source(String documentId,String chunkId,String faqId,String source,String question,String text) {}
    private final VectorSettings settings;
    public PgVectorRepository(VectorSettings settings) {this.settings=settings;}
    private Connection connection() throws SQLException {
        var properties=new Properties();properties.setProperty("user",settings.username());properties.setProperty("password",settings.password());
        properties.setProperty("connectTimeout","5");properties.setProperty("socketTimeout","30");
        return DriverManager.getConnection(settings.jdbcUrl(),properties);
    }
    // A transaction-scoped lock serializes schema checks and writes across application instances.
    private void prepare(Connection c) throws SQLException {
        c.setAutoCommit(false);
        try(var s=c.createStatement()) {
            s.execute("SET LOCAL statement_timeout = '20s'");
            s.execute("SELECT pg_advisory_xact_lock(8102631)");
            s.execute("CREATE EXTENSION IF NOT EXISTS vector");
            s.execute("CREATE TABLE IF NOT EXISTS faq_vector_config (id integer PRIMARY KEY CHECK(id=1), signature text NOT NULL)");
        }
        try(var s=c.prepareStatement("INSERT INTO faq_vector_config VALUES (1,?) ON CONFLICT DO NOTHING")) {s.setString(1,settings.signature());s.executeUpdate();}
        try(var s=c.createStatement();var r=s.executeQuery("SELECT signature FROM faq_vector_config WHERE id=1")) {
            if(!r.next() || !settings.signature().equals(r.getString(1))) throw new SQLException("Embedding configuration mismatch", "FV001");
        }
        try(var s=c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS faq_vectors (chunk_id text PRIMARY KEY, faq_id text NOT NULL, document_id text NOT NULL, source text NOT NULL, question text NOT NULL, content text NOT NULL, embedding vector("+settings.dimensions()+") NOT NULL)");
            s.execute("CREATE INDEX IF NOT EXISTS faq_vectors_cosine ON faq_vectors USING hnsw (embedding vector_cosine_ops)");
            s.execute("CREATE INDEX IF NOT EXISTS faq_vectors_source ON faq_vectors(source)");
        }
    }
    public void checkReady() throws SQLException {try(var c=connection()) {prepare(c);c.commit();}}
    /**
     * 在事务中替换同来源文档的全部片段向量，避免更新过程中出现半份数据。
     */
    public void replace(DocumentImporter.Report report,List<float[]> vectors) throws SQLException {
        if(vectors.size()!=report.chunks().size()) throw new IllegalArgumentException("向量条数不匹配");
        List<String> encoded=vectors.stream().map(v -> literal(v,settings.dimensions())).toList();
        try(var c=connection()) {
            prepare(c);
            try {
                // The sanitized filename is the document identity in this single-library demo.
                try(var s=c.prepareStatement("DELETE FROM faq_vectors WHERE source=?")) {s.setString(1,report.source());s.executeUpdate();}
                try(var s=c.prepareStatement("INSERT INTO faq_vectors VALUES (?,?,?,?,?,?,?::vector)")) {
                    for(int i=0;i<report.chunks().size();i++) {
                        var chunk=report.chunks().get(i);
                        s.setString(1,chunk.id());s.setString(2,chunk.faqId());s.setString(3,report.documentId());s.setString(4,report.source());
                        s.setString(5,chunk.question());s.setString(6,chunk.text());s.setString(7,encoded.get(i));s.addBatch();
                    }
                    s.executeBatch();
                }
                c.commit();
            } catch(SQLException | RuntimeException ex) {c.rollback();throw ex;}
        }
    }
    /** 按来源删除该文档的全部向量，用于删除最后一条 FAQ 或替换原始文档。 */
    public void deleteBySource(String source) throws SQLException {
        try(var c=connection()) {
            prepare(c);
            try(var s=c.prepareStatement("DELETE FROM faq_vectors WHERE source=?")) {s.setString(1,source);s.executeUpdate();}
            c.commit();
        }
    }
    /**
     * 按向量距离排序并结合分数阈值返回 Top-K 片段。
     */
    public List<Hit> search(float[] vector,int topK,double minScore) throws SQLException {
        if(topK<1 || topK>20 || !Double.isFinite(minScore) || minScore < -1 || minScore > 1) throw new IllegalArgumentException("检索参数无效");
        String literal=literal(vector,settings.dimensions());
        try(var c=connection()) {
            prepare(c);c.commit(); // release schema lock before retrieval
            try(var s=c.createStatement()) {s.execute("SET LOCAL hnsw.ef_search = 100");}
            try(var s=c.prepareStatement("SELECT chunk_id,faq_id,source,question,content,1-(embedding <=> ?::vector) AS score,document_id FROM faq_vectors ORDER BY embedding <=> ?::vector LIMIT ?")) {
                s.setQueryTimeout(20);s.setString(1,literal);s.setString(2,literal);s.setInt(3,topK);
                List<Hit> hits=new ArrayList<>();
                try(var r=s.executeQuery()) {while(r.next()) if(r.getDouble(6)>=minScore)
                    hits.add(new Hit(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getDouble(6),r.getString(7)));}
                c.commit();return hits;
            }
        }
    }
    /**
     * 按片段编号查询已存储原文，供引用溯源使用。
     */
    public Optional<Source> findSource(String chunkId) throws SQLException {
        try(var c=connection()) {
            prepare(c);c.commit();
            try(var s=c.prepareStatement("SELECT document_id,chunk_id,faq_id,source,question,content FROM faq_vectors WHERE chunk_id=?")) {
                s.setString(1,chunkId);s.setQueryTimeout(20);
                try(var r=s.executeQuery()) {
                    Optional<Source> result=r.next() ? Optional.of(new Source(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getString(6))) : Optional.empty();
                    c.commit();return result;
                }
            }
        }
    }
    static String literal(float[] vector,int dimensions) {
        if(vector.length!=dimensions) throw new IllegalArgumentException("向量维度不匹配");
        double norm=0;
        for(float n:vector) {if(!Float.isFinite(n)) throw new IllegalArgumentException("向量包含非有限数值");norm+=(double)n*n;}
        if(norm==0) throw new IllegalArgumentException("余弦检索不接受零向量");
        return Arrays.toString(vector);
    }
}
