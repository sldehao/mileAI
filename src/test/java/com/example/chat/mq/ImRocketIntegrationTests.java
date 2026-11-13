package com.example.chat.mq;

import com.example.chat.account.AccountService.Identity;
import com.example.chat.im.ImMessageService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.sql.DriverManager;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** 显式启用时使用本地 MySQL 与 RocketMQ；保留验收消息以便人工检查。 */
@EnabledIfEnvironmentVariable(named="RUN_IM_MQ_INTEGRATION", matches="true")
class ImRocketIntegrationTests {
    @Test void realMessageIsRetriedAndConsumedOnce() throws Exception {
        String password=System.getenv("BUSINESS_MYSQL_PASSWORD");
        com.example.chat.business.JdbcBusinessQueries.Connections db=()->DriverManager.getConnection("jdbc:mysql://127.0.0.1:3306/customer_service","root",password);
        var service=new ImMessageService(db);
        var delivery=new ImRocketDelivery(db,new ObjectMapper(),"127.0.0.1:9876","im_message_events",true);
        try {
            delivery.run(null);
            var user=new Identity("demo-user-a","demo-user-a","CUSTOMER","test","test");
            var room=service.open(user,"support-a");
            String clientId="mq-test-"+UUID.randomUUID();
            var sent=service.send(user,room.id(),clientId,"RocketMQ联调测试消息");
            assertTrue(service.send(user,room.id(),clientId,"RocketMQ联调测试消息").duplicate());
            String id=sent.message().id();
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(60);
            boolean done=false;
            while(System.nanoTime()<deadline) {
                try(var c=db.open();var s=c.prepareStatement("SELECT o.status,(SELECT COUNT(*) FROM cs_im_inbox i WHERE i.message_id=o.message_id) FROM cs_im_outbox o WHERE o.message_id=?")) {
                    s.setString(1,id);try(var r=s.executeQuery()) {if(r.next() && "SENT".equals(r.getString(1)) && r.getInt(2)==1){done=true;break;}}
                }
                Thread.sleep(500);
            }
            assertTrue(done,"消息未在60秒内被消费: "+id);
            assertFalse(delivery.recordConsumed(new ImRocketDelivery.Event(id,id,room.id(),sent.message().seq())));
            System.out.println("IM_MQ_ACCEPTANCE messageId="+id+" traceId="+id+" seq="+sent.message().seq());
        } finally {delivery.stop();}
    }
}
