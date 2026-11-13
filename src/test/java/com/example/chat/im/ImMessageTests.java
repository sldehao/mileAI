package com.example.chat.im;

import com.example.chat.account.AccountService.Identity;
import org.junit.jupiter.api.*;
import org.springframework.web.server.ResponseStatusException;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/** 使用真实事务与唯一索引验证并发重试；H2 MySQL模式不替代本机MySQL验收。 */
class ImMessageTests {
    final Identity customer=new Identity("customer","customer","CUSTOMER","session","csrf");
    final Identity support=new Identity("support","support","SUPPORT","session","csrf");
    String url;ImMessageService service;String room;
    @BeforeEach void setup()throws Exception {
        url="jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000";
        try(var c=DriverManager.getConnection(url);var s=c.createStatement()) {
            s.execute("CREATE TABLE cs_users(id VARCHAR(128) PRIMARY KEY,role VARCHAR(16),enabled BOOLEAN)");
            s.execute("INSERT INTO cs_users VALUES('customer','CUSTOMER',TRUE),('support','SUPPORT',TRUE),('outsider','CUSTOMER',TRUE)");
            s.execute("CREATE TABLE cs_support_assignments(customer_id VARCHAR(128),support_id VARCHAR(128),PRIMARY KEY(customer_id,support_id))");
            s.execute("INSERT INTO cs_support_assignments VALUES('customer','support')");
            String migration=Files.readString(Path.of("sql/im-messages.sql")).split("-- 两项查询")[0]
                .replaceAll("CHARACTER SET [a-zA-Z0-9_]+ COLLATE [a-zA-Z0-9_]+","").replace("ENGINE=InnoDB","");
            for(String statement:migration.split(";"))if(!statement.isBlank())s.execute(statement);
            String outbox=Files.readString(Path.of("sql/im-outbox.sql"))
                .replaceAll("CHARACTER SET [a-zA-Z0-9_]+ COLLATE [a-zA-Z0-9_]+","").replace("ENGINE=InnoDB","");
            for(String statement:outbox.split(";"))if(!statement.isBlank())s.execute(statement);
        }
        service=new ImMessageService(()->DriverManager.getConnection(url));room=service.open(customer,"support").id();
    }
    @AfterEach void cleanup()throws Exception {try(var c=DriverManager.getConnection(url);var s=c.createStatement()){s.execute("DROP ALL OBJECTS");s.execute("SHUTDOWN");}}
    @Test void retryReturnsSameMessageAndChangedPayloadConflicts() {
        var first=service.send(customer,room,"retry-1","你好");var retry=service.send(customer,room,"retry-1","你好");
        assertFalse(first.duplicate());assertTrue(retry.duplicate());assertEquals(first.message().id(),retry.message().id());
        assertEquals(409,assertThrows(ResponseStatusException.class,()->service.send(customer,room,"retry-1","其他正文")).getStatusCode().value());
        assertEquals(1,service.list(customer,room,0,100).size());
        assertEquals(2,service.send(support,room,"retry-1","收到").message().seq());
    }
    @Test void retryCreatesExactlyOneOutboxEvent() throws Exception {
        var first=service.send(customer,room,"event-retry","测试真实事件");
        service.send(customer,room,"event-retry","测试真实事件");
        try(var c=DriverManager.getConnection(url);var s=c.prepareStatement("SELECT message_id,conversation_id,seq,status FROM cs_im_outbox")) {
            try(var r=s.executeQuery()) {
                assertTrue(r.next());assertEquals(first.message().id(),r.getString(1));
                assertEquals(room,r.getString(2));assertEquals(1,r.getLong(3));assertEquals("PENDING",r.getString(4));assertFalse(r.next());
            }
        }
    }
    @Test void concurrentRetriesOnlyInsertOnce()throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(8);
        try {
            List<Callable<ImMessageService.Sent>> jobs=new ArrayList<>();
            for(int i=0;i<16;i++)jobs.add(()->service.send(customer,room,"same-id","同一条消息"));
            Set<String> ids=new HashSet<>();int inserted=0;
            for(var future:pool.invokeAll(jobs)){var result=future.get();ids.add(result.message().id());if(!result.duplicate())inserted++;}
            assertEquals(1,ids.size());assertEquals(1,inserted);assertEquals(1,service.list(customer,room,0,100).size());
        }finally{pool.shutdownNow();}
    }
    @Test void concurrentMessagesHaveUniqueIncreasingSequences()throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(6);
        try {
            List<Callable<ImMessageService.Sent>> jobs=new ArrayList<>();
            for(int i=0;i<18;i++){final int index=i;jobs.add(()->service.send(customer,room,"message-"+index,"消息"+index));}
            for(var future:pool.invokeAll(jobs))future.get();
            var messages=service.list(customer,room,0,100);assertEquals(18,messages.size());
            for(int i=0;i<18;i++)assertEquals(i+1,messages.get(i).seq());
            assertEquals(8,service.list(customer,room,10,100).size());
        }finally{pool.shutdownNow();}
    }
    @Test void acknowledgementsAreMonotonicAndRecipientOnly() {
        var message=service.send(customer,room,"ack-1","你好").message();
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.ack(customer,room,message.id(),"READ")).getStatusCode().value());
        var delivered=service.ack(support,room,message.id(),"DELIVERED");assertEquals("DELIVERED",delivered.status());assertNull(delivered.readAt());
        var read=service.ack(support,room,message.id(),"READ");assertNotNull(read.deliveredAt());assertNotNull(read.readAt());
        var late=service.ack(support,room,message.id(),"DELIVERED");assertEquals("READ",late.status());assertEquals(read.readAt(),late.readAt());assertEquals(read.deliveredAt(),late.deliveredAt());
    }
    @Test void assignmentRevocationAndOutsidersCannotReadOrSend()throws Exception {
        var outsider=new Identity("outsider","outsider","CUSTOMER","s","c");
        assertEquals(404,assertThrows(ResponseStatusException.class,()->service.list(outsider,room,0,50)).getStatusCode().value());
        try(var c=DriverManager.getConnection(url);var s=c.createStatement()){s.executeUpdate("DELETE FROM cs_support_assignments");}
        assertEquals(403,assertThrows(ResponseStatusException.class,()->service.send(customer,room,"blocked","你好")).getStatusCode().value());
    }
}
