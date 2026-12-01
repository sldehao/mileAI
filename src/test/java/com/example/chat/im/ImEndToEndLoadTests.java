package com.example.chat.im;

import com.example.chat.account.AccountService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** 使用本机真实数据库和 HTTP/WebSocket；验收数据保留在本机。 */
@EnabledIfEnvironmentVariable(named="RUN_IM_E2E",matches="true")
@org.springframework.test.context.ActiveProfiles("mysql-tools")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"app.web.allowed-origins=http://127.0.0.1:5173"})
class ImEndToEndLoadTests {
    @LocalServerPort int port;
    @Autowired AccountService accounts;
    final ObjectMapper json=new ObjectMapper();
    final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    record Login(String token,String csrf) {}
    Login login(String file,String username) throws Exception {
        String password=Files.readAllLines(Path.of(file)).stream().filter(line->line.startsWith("初始密码：")).findFirst().orElseThrow().substring("初始密码：".length());
        var auth=accounts.login(username,password);return new Login(auth.token(),auth.identity().csrf());
    }
    com.fasterxml.jackson.databind.JsonNode post(String path,Object body,Login login) throws Exception {
        var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json")
                .header("Cookie","CS_SESSION="+login.token()).header("X-CSRF-Token",login.csrf())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var response=http.send(req,HttpResponse.BodyHandlers.ofString());assertEquals(200,response.statusCode(),response.body());return json.readTree(response.body());
    }
    static class Listener implements WebSocket.Listener {
        final BlockingQueue<String> incoming=new LinkedBlockingQueue<>();final StringBuilder data=new StringBuilder();
        @Override public CompletionStage<?> onText(WebSocket ws,CharSequence part,boolean last) {data.append(part);if(last){incoming.add(data.toString());data.setLength(0);}ws.request(1);return null;}
        @Override public void onOpen(WebSocket ws){ws.request(1);}
    }
    WebSocket connect(String room,long after,Login login,Listener listener) {
        return http.newWebSocketBuilder().header("Origin","http://127.0.0.1:5173").header("Cookie","CS_SESSION="+login.token())
                .connectTimeout(Duration.ofSeconds(5)).buildAsync(URI.create("ws://127.0.0.1:"+port+"/ws/im?conversationId="+room+"&afterSeq="+after),listener).join();
    }
    @Test void delayDuplicatesAndReconnect() throws Exception {
        Login customer=login(".local/customer-account.txt","demo_user_a"),support=login(".local/support-account.txt","support_a");
        String room=post("/api/im/conversations",Map.of("peerId","support-a"),customer).path("id").asText();
        var baseline=post("/api/im/conversations",Map.of("peerId","support-a"),customer).path("lastSeq").asLong();
        Listener listener=new Listener();WebSocket ws=connect(room,baseline,support,listener);
        String clientId="load-"+UUID.randomUUID(),path="/api/im/conversations/"+room+"/messages";
        ExecutorService pool=Executors.newFixedThreadPool(6);long started=System.nanoTime();
        try {
            List<Callable<com.fasterxml.jackson.databind.JsonNode>> requests=new ArrayList<>();
            for(int i=0;i<12;i++)requests.add(()->{Thread.sleep(150);return post(path,Map.of("clientMessageId",clientId,"content","链路延迟与重复消息验收"),customer);});
            Set<String> ids=new HashSet<>();int created=0;
            for(var future:pool.invokeAll(requests)){var result=future.get();ids.add(result.path("message").path("id").asText());if(!result.path("duplicate").asBoolean())created++;}
            assertEquals(1,ids.size());assertEquals(1,created);
            var first=json.readTree(Objects.requireNonNull(listener.incoming.poll(12,TimeUnit.SECONDS),"未收到实时消息")).path("message");
            assertEquals(ids.iterator().next(),first.path("id").asText());long last=first.path("seq").asLong();
            ws.sendClose(WebSocket.NORMAL_CLOSURE,"offline").join();
            var offline=post(path,Map.of("clientMessageId","offline-"+UUID.randomUUID(),"content","断线补拉验收"),customer).path("message");
            Listener resumed=new Listener();WebSocket ws2=connect(room,last,support,resumed);
            try {var recovered=json.readTree(Objects.requireNonNull(resumed.incoming.poll(12,TimeUnit.SECONDS),"未补拉离线消息")).path("message");
                assertEquals(offline.path("id").asText(),recovered.path("id").asText());assertEquals(last+1,recovered.path("seq").asLong());
                System.out.println("IM_E2E requests=12 concurrency=6 delayMs=150 unique="+ids.size()+" inserted="+created+" firstSeq="+last+" resumedSeq="+recovered.path("seq").asLong()+" elapsedMs="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
            } finally {ws2.abort();}
        } finally {pool.shutdownNow();ws.abort();}
    }
}
