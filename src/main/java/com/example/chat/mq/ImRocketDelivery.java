package com.example.chat.mq;

import com.example.chat.business.JdbcBusinessQueries.Connections;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.client.producer.SendStatus;
import org.apache.rocketmq.common.message.Message;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 事务发件箱发布真实 IM 消息事件；重复投递通过 messageId 识别。 */
@Component
@Profile("mysql-tools")
@ConditionalOnProperty(name="im.mq.enabled", havingValue="true")
public class ImRocketDelivery implements ApplicationRunner {
    private static final Logger log=LoggerFactory.getLogger(ImRocketDelivery.class);
    public record Event(String traceId,String messageId,String conversationId,long seq) {}
    private final Connections db;
    private final ObjectMapper mapper;
    private final String nameserver,topic;
    private final boolean failFirst;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private DefaultMQProducer producer;
    private DefaultMQPushConsumer consumer;
    public ImRocketDelivery(Connections db,ObjectMapper mapper,@Value("${im.mq.nameserver:127.0.0.1:9876}") String nameserver,@Value("${im.mq.topic:im_message_events}") String topic,@Value("${im.mq.test-fail-first:false}") boolean failFirst) {
        this.db=db;this.mapper=mapper;this.nameserver=nameserver;this.topic=topic;this.failFirst=failFirst;
    }
    @Override public void run(ApplicationArguments args) throws Exception {
        producer=new DefaultMQProducer("im_event_publisher");producer.setNamesrvAddr(nameserver);producer.start();
        consumer=new DefaultMQPushConsumer("im_event_consumer");consumer.setNamesrvAddr(nameserver);consumer.subscribe(topic,"*");
        consumer.registerMessageListener((MessageListenerConcurrently)(messages,context)->{
            for(var msg:messages) try {
                Event event=mapper.readValue(msg.getBody(),Event.class);
                log.info("IM event received traceId={} messageId={} conversationId={} seq={} attempt={}",event.traceId(),event.messageId(),event.conversationId(),event.seq(),msg.getReconsumeTimes()+1);
                if(failFirst && msg.getReconsumeTimes()==0) throw new IllegalStateException("测试首次消费失败");
                boolean inserted=recordConsumed(event);
                log.info("IM event processed traceId={} messageId={} duplicate={}",event.traceId(),event.messageId(),!inserted);
            } catch(Exception error) {log.warn("IM event processing failed brokerMessageId={}",msg.getMsgId(),error);return ConsumeConcurrentlyStatus.RECONSUME_LATER;}
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        consumer.start();worker.scheduleWithFixedDelay(this::publishOne,0,2,TimeUnit.SECONDS);
    }
    /** 业务处理记录与幂等键同事务提交；数据库失败时由调用方请求重试。 */
    boolean recordConsumed(Event event) throws Exception {
        if(event.messageId()==null || !event.messageId().equals(event.traceId())) throw new IllegalArgumentException("事件追踪ID无效");
        try(var c=db.open()) {
            try(var s=c.prepareStatement("INSERT INTO cs_im_inbox(message_id,conversation_id,seq,consumed_at) SELECT id,conversation_id,seq,? FROM cs_im_messages WHERE id=? AND conversation_id=? AND seq=?")) {
                s.setLong(1,System.currentTimeMillis());s.setString(2,event.messageId());s.setString(3,event.conversationId());s.setLong(4,event.seq());
                int count=s.executeUpdate();
                if(count!=1) throw new IllegalStateException("事件未匹配实际消息");
                return true;
            } catch(java.sql.SQLException error) {
                if(error.getErrorCode()!=1062) throw error;
                try(var check=c.prepareStatement("SELECT 1 FROM cs_im_inbox WHERE message_id=? AND conversation_id=? AND seq=?")) {
                    check.setString(1,event.messageId());check.setString(2,event.conversationId());check.setLong(3,event.seq());try(var r=check.executeQuery()){if(!r.next())throw error;}
                }
                return false;
            }
        }
    }
    /** 在持有行锁时发布并记录结果；异常回滚后，下次轮询重发。 */
    void publishOne() {
        try(var c=db.open()) {
            c.setAutoCommit(false);
            try {
                Event event=null;
                try(var s=c.prepareStatement("SELECT message_id,conversation_id,seq FROM cs_im_outbox WHERE status='PENDING' ORDER BY created_at,message_id LIMIT 1 FOR UPDATE")) {
                    try(var r=s.executeQuery()) {if(r.next())event=new Event(r.getString(1),r.getString(1),r.getString(2),r.getLong(3));}
                }
                if(event==null){c.commit();return;}
                var message=new Message(topic,"im",event.messageId(),mapper.writeValueAsBytes(event));
                message.putUserProperty("traceId",event.traceId());
                var sent=producer.send(message);
                if(sent.getSendStatus()!=SendStatus.SEND_OK)throw new IllegalStateException("Broker 未确认消息持久接收: "+sent.getSendStatus());
                try(var s=c.prepareStatement("UPDATE cs_im_outbox SET status='SENT', attempts=attempts+1, sent_at=? WHERE message_id=?")) {
                    s.setLong(1,System.currentTimeMillis());s.setString(2,event.messageId());s.executeUpdate();
                }
                c.commit();log.info("IM event published traceId={} messageId={} brokerMessageId={}",event.traceId(),event.messageId(),sent.getMsgId());
            } catch(Exception error) {c.rollback();throw error;}
        } catch(Exception error) {log.warn("IM outbox publication failed; will retry",error);}
    }
    @PreDestroy public void stop() {worker.shutdownNow();if(consumer!=null)consumer.shutdown();if(producer!=null)producer.shutdown();}
}
