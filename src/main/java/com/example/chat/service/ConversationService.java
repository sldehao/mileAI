package com.example.chat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.time.Duration;
import java.util.*;
import static com.example.chat.service.LargeModelClient.*;

@Service
public class ConversationService {
    private final StringRedisTemplate redis;
    private final LargeModelClient model;
    private final ObjectMapper json;
    private final int rounds, contextTokens;
    private final Duration ttl;
    public record Turn(String user, String assistant) {}
    public record Result(String conversationId, String reply, String model, Usage usage, String finishReason) {}
    public ConversationService(StringRedisTemplate redis, LargeModelClient model, ObjectMapper json,
            @Value("${chat.history.max-rounds:5}") int rounds,
            @Value("${chat.history.context-tokens:8192}") int contextTokens,
            @Value("${chat.history.ttl-seconds:86400}") long ttlSeconds) {
        if (rounds < 1 || contextTokens < 1 || ttlSeconds < 1) throw new IllegalArgumentException("会话配置必须为正数");
        this.redis=redis; this.model=model; this.json=json;
        this.rounds=rounds; this.contextTokens=contextTokens; this.ttl=Duration.ofSeconds(ttlSeconds);
    }
    public Result chat(String conversationId, String message) {
        String id=conversationId == null ? UUID.randomUUID().toString() : conversationId;
        String key="chat:history:"+id, lock=key+":lock", owner=UUID.randomUUID().toString();
        boolean acquired=false;
        try {
            acquired=Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,owner,Duration.ofMinutes(3)));
            if (!acquired) throw new ChatFailure(HttpStatus.CONFLICT,"CONVERSATION_BUSY","该会话正在处理请求，请稍后重试");
            String stored=redis.opsForValue().get(key);
            List<Turn> history=stored == null ? new ArrayList<>() :
                    new ArrayList<>(Arrays.asList(json.readValue(stored,Turn[].class)));
            List<Turn> selected=select(history,message);
            ChatResult answer=model.chat(message,selected);
            selected.add(new Turn(message,answer.reply()));
            if (selected.size()>rounds) selected=new ArrayList<>(selected.subList(selected.size()-rounds,selected.size()));
            String payload=json.writeValueAsString(selected);
            Long saved=redis.execute(new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[2]) == ARGV[1] then redis.call('set',KEYS[1],ARGV[2],'EX',ARGV[3]); return 1 else return 0 end",Long.class),
                    List.of(key,lock),owner,payload,Long.toString(ttl.toSeconds()));
            if (!Long.valueOf(1).equals(saved)) throw new ChatFailure(HttpStatus.CONFLICT,"CONVERSATION_EXPIRED","会话处理超时，请重试");
            return new Result(id,answer.reply(),answer.model(),answer.usage(),answer.finishReason());
        } catch (org.springframework.dao.DataAccessException ex) {
            throw new ChatFailure(HttpStatus.SERVICE_UNAVAILABLE,"HISTORY_UNAVAILABLE","Redis 会话服务不可用");
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new ChatFailure(HttpStatus.INTERNAL_SERVER_ERROR,"HISTORY_INVALID","会话历史格式异常");
        } finally {
            if (acquired) {
                try {
                    redis.execute(new DefaultRedisScript<>("if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",Long.class),List.of(lock),owner);
                } catch (org.springframework.dao.DataAccessException ignored) { /* 锁将自动过期。 */ }
            }
        }
    }
    List<Turn> select(List<Turn> history,String message) {
        long budget=model.baseBudget(message);
        if (budget>contextTokens) throw new ChatFailure(HttpStatus.BAD_REQUEST,"TOKEN_BUDGET_EXCEEDED","当前问题与系统提示词超过上下文预算");
        LinkedList<Turn> selected=new LinkedList<>();
        for(int i=history.size()-1;i>=0 && selected.size()<rounds;i--) {
            Turn t=history.get(i);
            long cost=LargeModelClient.estimate(t.user())+LargeModelClient.estimate(t.assistant());
            if(budget+cost>contextTokens) break;
            selected.addFirst(t);budget+=cost;
        }
        return new ArrayList<>(selected);
    }
}
