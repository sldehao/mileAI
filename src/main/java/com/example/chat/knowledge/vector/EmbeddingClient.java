package com.example.chat.knowledge.vector;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.springframework.http.HttpStatus.*;
import com.example.chat.service.LargeModelClient.ChatFailure;

/**
 * 向量化客户端：将文字转换为向量，并校验数量、维度和数值；不生成聊天回答。
 */
@Component
@ConditionalOnProperty(name="faq.vector.enabled", havingValue="true")
public class EmbeddingClient {
    private final VectorSettings settings;
    private final ObjectMapper mapper;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public EmbeddingClient(VectorSettings settings, ObjectMapper mapper) { this.settings=settings; this.mapper=mapper; }
    /**
     * 批量请求文本向量，并验证响应与输入一一对应、维度正确且数值有效。
     */
    public List<float[]> embed(List<String> texts) {
        if (settings.apiKey().isBlank()) throw new ChatFailure(SERVICE_UNAVAILABLE,"EMBEDDING_KEY_MISSING","请设置 EMBEDDING_API_KEY");
        // Conservative UTF-8 byte guard, not an exact tokenizer. Batches have at most 16 inputs.
        if (texts.isEmpty() || texts.size()>16 || texts.stream().anyMatch(t -> t.isBlank() || t.getBytes(StandardCharsets.UTF_8).length>8000))
            throw new ChatFailure(BAD_REQUEST,"EMBEDDING_INPUT_LIMIT","请缩短问题或降低分块大小，每段含问题最多 8000 UTF-8 字节");
        try {
            String body=mapper.writeValueAsString(Map.of("model",settings.model(),"input",texts,
                    "encoding_format","float","dimensions",settings.dimensions()));
            var request=HttpRequest.newBuilder(URI.create(settings.embeddingUrl())).timeout(Duration.ofSeconds(45))
                    .header("Authorization","Bearer "+settings.apiKey()).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200) {
                if (response.statusCode()==429) {
                    var error=mapper.readTree(response.body()).path("error");
                    if ("insufficient_quota".equals(error.path("type").asText())
                            || "insufficient_quota".equals(error.path("code").asText())
                            || "credit_balance_exhausted".equals(error.path("code").asText()))
                        throw new ChatFailure(SERVICE_UNAVAILABLE,"EMBEDDING_QUOTA_EXHAUSTED","向量模型账户额度不足，请补充 API 额度后重试");
                    throw new ChatFailure(TOO_MANY_REQUESTS,"EMBEDDING_RATE_LIMITED","向量模型请求受限，请稍后重试");
                }
                throw new ChatFailure(BAD_GATEWAY,"EMBEDDING_HTTP_ERROR","向量模型调用失败，HTTP "+response.statusCode());
            }
            return decode(response.body(),texts.size());
        } catch(ChatFailure ex) {throw ex;}
        catch(InterruptedException ex) {Thread.currentThread().interrupt();throw new ChatFailure(SERVICE_UNAVAILABLE,"EMBEDDING_CANCELLED","向量请求已取消");}
        catch(HttpTimeoutException ex) {throw new ChatFailure(GATEWAY_TIMEOUT,"EMBEDDING_TIMEOUT","向量模型请求超时");}
        catch(Exception ex) {throw new ChatFailure(BAD_GATEWAY,"EMBEDDING_FAILURE","无法读取向量模型响应");}
    }
    List<float[]> decode(String body,int count) throws Exception {
        var root=mapper.readTree(body); var data=root.path("data");
        if(!data.isArray() || data.size()!=count) throw new IllegalArgumentException("向量条数不匹配");
        float[][] result=new float[count][];
        for(var item:data) {
            int index=item.path("index").asInt(-1);
            if(index<0 || index>=count || result[index]!=null) throw new IllegalArgumentException("向量索引无效");
            var vector=item.path("embedding");
            if(!vector.isArray() || vector.size()!=settings.dimensions()) throw new IllegalArgumentException("向量维度不匹配");
            float[] values=new float[vector.size()];
            for(int i=0;i<values.length;i++) {
                if(!vector.get(i).isNumber()) throw new IllegalArgumentException("向量数值无效");
                values[i]=vector.get(i).floatValue();
            }
            PgVectorRepository.literal(values,settings.dimensions());
            result[index]=values;
        }
        return Arrays.asList(result);
    }
}
