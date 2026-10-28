package com.example.chat.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.*;
import org.springframework.data.redis.core.script.RedisScript;
import reactor.core.publisher.Flux;
import java.time.Duration;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class StreamingTests {
    @Test void streamsChunksThenSaves() {
        var redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        when(redis.execute(any(RedisScript.class),anyList(),anyString(),anyString(),anyString())).thenReturn(1L);
        var model=mock(LargeModelClient.class);
        when(model.stream(eq("hi"),anyList())).thenReturn(Flux.just("你","好"));
        var service=new ConversationService(redis,model,new ObjectMapper(),5,8192,86400);
        var events=service.stream("stream-test","hi").collectList().block(Duration.ofSeconds(5));
        assertEquals(java.util.List.of("start","delta","delta","done"),events.stream().map(e->e.event()).toList());
        assertEquals("你",events.get(1).data().text());
        verify(redis).execute(any(RedisScript.class),anyList(),anyString(),contains("你好"),eq("86400"));
    }
    @Test void failedStreamDoesNotSave() {
        var redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var model=mock(LargeModelClient.class);
        when(model.stream(eq("hi"),anyList())).thenReturn(Flux.concat(Flux.just("partial"),Flux.error(new RuntimeException())));
        var service=new ConversationService(redis,model,new ObjectMapper(),5,8192,86400);
        var events=service.stream("stream-test","hi").collectList().block(Duration.ofSeconds(5));
        assertEquals("error",events.get(events.size()-1).event());
        verify(redis,never()).execute(any(RedisScript.class),anyList(),anyString(),anyString(),anyString());
        verify(redis).execute(any(RedisScript.class),anyList(),anyString());
    }

    @Test void timeoutDoesNotSaveAndEmitsError() {
        var redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var model=mock(LargeModelClient.class);
        when(model.stream(eq("hi"),anyList())).thenReturn(Flux.never());
        var service=new ConversationService(redis,model,new ObjectMapper(),5,8192,86400);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"streamTimeoutSeconds",1L);
        var events=service.stream("timeout-test","hi").collectList().block(Duration.ofSeconds(5));
        assertEquals("MODEL_TIMEOUT",events.get(events.size()-1).data().code());
        verify(redis,never()).execute(any(RedisScript.class),anyList(),anyString(),anyString(),anyString());
    }
    @Test void cancellationReleasesLockWithoutSaving() throws Exception {
        var redis=mock(StringRedisTemplate.class);
        ValueOperations<String,String> values=mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(true);
        var released=new java.util.concurrent.CountDownLatch(1);
        when(redis.execute(any(RedisScript.class),anyList(),anyString())).thenAnswer(invocation -> {released.countDown();return 1L;});
        var model=mock(LargeModelClient.class);
        when(model.stream(eq("hi"),anyList())).thenReturn(Flux.concat(Flux.just("partial"),Flux.never()));
        var service=new ConversationService(redis,model,new ObjectMapper(),5,8192,86400);
        service.stream("cancel-test","hi").take(2).collectList().block(Duration.ofSeconds(5));
        assertTrue(released.await(3,java.util.concurrent.TimeUnit.SECONDS));
        verify(redis,never()).execute(any(RedisScript.class),anyList(),anyString(),anyString(),anyString());
    }
}
