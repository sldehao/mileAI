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

/**
 * 普通多轮会话服务：使用 Redis 保存最近问答，并控制上下文预算和同会话并发。
 */
@Service
public class ConversationService {
    private final StringRedisTemplate redis;
    private final LargeModelClient model;
    private final ObjectMapper json;
    private final int rounds, contextTokens;
    private final Duration ttl;
    @Value("${chat.governance.stream-timeout-seconds:120}")
    private long streamTimeoutSeconds=120;
    @jakarta.annotation.PostConstruct
    void validateTimeout() {
        if(streamTimeoutSeconds<1 || streamTimeoutSeconds>150)
            throw new IllegalArgumentException("流式总超时必须为 1 到 150 秒，为 Redis 锁释放预留时间");
    }
    private final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(getClass());
    /**
     * 一轮完整问答：user 为用户输入，assistant 为最终回复；不把单条消息当成一轮。
     */
    public record Turn(String user, String assistant) {}
    /**
     * 普通聊天响应：会话编号、回答、模型信息、Token 消耗和结束原因。
     */
    public record Result(String conversationId, String reply, String model, Usage usage, String finishReason) {}
    public ConversationService(StringRedisTemplate redis, LargeModelClient model, ObjectMapper json,
            @Value("${chat.history.max-rounds:5}") int rounds,
            @Value("${chat.history.context-tokens:8192}") int contextTokens,
            @Value("${chat.history.ttl-seconds:86400}") long ttlSeconds) {
        if (rounds < 1 || contextTokens < 1 || ttlSeconds < 1) throw new IllegalArgumentException("会话配置必须为正数");
        this.redis=redis; this.model=model; this.json=json;
        this.rounds=rounds; this.contextTokens=contextTokens; this.ttl=Duration.ofSeconds(ttlSeconds);
    }
    /**
     * 锁定同一会话，读取并裁剪历史，调用模型后保存完整问答，最后释放锁。
     */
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
            private record Session(String id,String key,String lock,String owner,List<Turn> history) {}
    /**
     * 流式事件数据：关联会话编号，携带文本片段或错误码。
     */
    public record StreamEvent(String conversationId,String text,String code) {}
    /**
     * 为流式请求获取会话锁并加载历史；初始化失败时及时释放锁。
     */
    private Session open(String id,String message) throws Exception {
        String key="chat:history:"+id, lock=key+":lock", owner=UUID.randomUUID().toString();
        if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,owner,Duration.ofMinutes(3))))
            throw new ChatFailure(HttpStatus.CONFLICT,"CONVERSATION_BUSY","该会话正在处理请求");
        try {
            String stored=redis.opsForValue().get(key);
            List<Turn> history=stored == null ? List.of() : Arrays.asList(json.readValue(stored,Turn[].class));
            return new Session(id,key,lock,owner,select(history,message));
        } catch (Exception ex) {
            release(new Session(id,key,lock,owner,List.of()));
            throw ex;
        }
    }
    /**
     * 仅当 Redis 中的锁令牌属于本次请求时删除锁，避免误删其他请求的新锁。
     */
    private void release(Session s) {
        try { redis.execute(new DefaultRedisScript<>("if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1]) else return 0 end",Long.class),List.of(s.lock()),s.owner()); }
        catch (org.springframework.dao.DataAccessException ex) { log.warn("Redis lock cleanup failed; lock will expire"); }
    }
    /**
     * 只保存完整问答，按最近轮数裁剪，并在 Lua 中原子校验锁所有权后写入。
     */
    private void save(Session s,String message,String reply) throws Exception {
        var history=new ArrayList<>(s.history());
        history.add(new Turn(message,reply));
        if(history.size()>rounds) history=new ArrayList<>(history.subList(history.size()-rounds,history.size()));
        Long saved=redis.execute(new DefaultRedisScript<>(
                "if redis.call('get',KEYS[2]) == ARGV[1] then redis.call('set',KEYS[1],ARGV[2],'EX',ARGV[3]); return 1 else return 0 end",Long.class),
                List.of(s.key(),s.lock()),s.owner(),json.writeValueAsString(history),Long.toString(ttl.toSeconds()));
        if(!Long.valueOf(1).equals(saved)) throw new ChatFailure(HttpStatus.CONFLICT,"CONVERSATION_EXPIRED","会话已超时");
    }
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<StreamEvent>> stream(String conversationId,String message) {
        String id=conversationId == null ? UUID.randomUUID().toString() : conversationId;
        var scheduler=reactor.core.scheduler.Schedulers.boundedElastic();
        return reactor.core.publisher.Flux.defer(() -> {
            StringBuilder answer=new StringBuilder();
            java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
            return reactor.core.publisher.Flux.usingWhen(
                reactor.core.publisher.Mono.fromCallable(() -> open(id,message)).subscribeOn(scheduler),
                session -> reactor.core.publisher.Flux.concat(
                    reactor.core.publisher.Mono.just(event("start",id,"",null)),
                    model.stream(message,session.history()).<org.springframework.http.codec.ServerSentEvent<StreamEvent>>handle((part,sink) -> {
                        if(part.text()!=null&&!part.text().isEmpty()) {
                            if(finished.get()) {sink.error(new IllegalStateException("结束后收到文本"));return;}
                            answer.append(part.text());sink.next(event("delta",id,part.text(),null));
                        }
                        if(part.finishReason()!=null&&!part.finishReason().isBlank()) {
                            if(!"stop".equalsIgnoreCase(part.finishReason())) {sink.error(new IllegalStateException("模型未正常结束"));return;}
                            finished.set(true); // 重复 stop 不触发重复保存。
                        }
                    }).takeUntilOther(reactor.core.publisher.Mono.delay(Duration.ofSeconds(streamTimeoutSeconds))
                        .flatMap(tick -> reactor.core.publisher.Mono.error(new java.util.concurrent.TimeoutException()))),
                    reactor.core.publisher.Mono.fromCallable(() -> {
                        if(!finished.get()||answer.isEmpty()) throw new IllegalStateException("模型流未完整结束");
                        save(session,message,answer.toString());
                        return event("done",id,"",null);
                    }).subscribeOn(scheduler)),
                session -> reactor.core.publisher.Mono.fromRunnable(() -> release(session)).subscribeOn(scheduler),
                (session,error) -> reactor.core.publisher.Mono.fromRunnable(() -> release(session)).subscribeOn(scheduler),
                session -> reactor.core.publisher.Mono.fromRunnable(() -> release(session)).subscribeOn(scheduler));
        }).onErrorResume(ex -> {
            Throwable cause=reactor.core.Exceptions.unwrap(ex);
            while(cause.getCause()!=null && !(cause instanceof ChatFailure)
                    && !(cause instanceof java.util.concurrent.TimeoutException)
                    && !(cause instanceof org.springframework.dao.DataAccessException)) cause=cause.getCause();
            String code=cause instanceof ChatFailure failure ? failure.code :
                    cause instanceof java.util.concurrent.TimeoutException ? "MODEL_TIMEOUT" :
                    cause instanceof org.springframework.dao.DataAccessException ? "HISTORY_UNAVAILABLE" : "STREAM_FAILED";
            log.warn("SSE failed code={} exceptionType={}",code,cause.getClass().getSimpleName());
            return reactor.core.publisher.Mono.just(event("error",id,"流式请求失败，请稍后重试",code));
        });
    }
    private org.springframework.http.codec.ServerSentEvent<StreamEvent> event(String name,String id,String text,String code) {
        return org.springframework.http.codec.ServerSentEvent.<StreamEvent>builder(new StreamEvent(id,text,code)).event(name).build();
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
