package com.example.chat.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.message.Message;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.annotation.PreDestroy;
import java.util.UUID;

/** 可选的 RocketMQ 投递演示；默认关闭，不参与真实 IM 消息投递。 */
@Component
@ConditionalOnProperty(name="demo.mq.enabled", havingValue="true")
public class MessageDeliveryDemo implements ApplicationRunner {
    private static final Logger log=LoggerFactory.getLogger(MessageDeliveryDemo.class);
    private final ObjectMapper json;
    private final String nameserver;
    private final String topic;
    private DefaultMQProducer producer;
    private DefaultMQPushConsumer consumer;
    public record Event(String traceId,String messageId,String content,boolean failFirst) {}
    public MessageDeliveryDemo(ObjectMapper json,@Value("${demo.mq.nameserver:127.0.0.1:9876}") String nameserver,
            @Value("${demo.mq.topic:im_delivery_demo}") String topic) {this.json=json;this.nameserver=nameserver;this.topic=topic;}

    @Override public void run(ApplicationArguments args) throws Exception {
        consumer=new DefaultMQPushConsumer("im_delivery_demo_consumer");
        consumer.setNamesrvAddr(nameserver);
        consumer.setMaxReconsumeTimes(3);
        consumer.subscribe(topic,"*");
        consumer.registerMessageListener((org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently)(messages,context)->{
            for(var message:messages) {
                try {
                    Event event=json.readValue(message.getBody(),Event.class);
                    log.info("MQ consume traceId={} messageId={} attempt={}",event.traceId(),event.messageId(),message.getReconsumeTimes()+1);
                    if(event.failFirst() && message.getReconsumeTimes()==0) throw new IllegalStateException("模拟首次消费失败");
                    log.info("MQ consumed traceId={} messageId={}",event.traceId(),event.messageId());
                } catch(Exception ex) {
                    log.warn("MQ consume failed brokerMessageId={} retryCount={}",message.getMsgId(),message.getReconsumeTimes());
                    return ConsumeConcurrentlyStatus.RECONSUME_LATER;
                }
            }
            return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
        });
        consumer.start();
        producer=new DefaultMQProducer("im_delivery_demo_producer");
        producer.setNamesrvAddr(nameserver);
        producer.start();
        Event event=new Event(UUID.randomUUID().toString(),UUID.randomUUID().toString(),"模拟客服消息",true);
        Message message=new Message(topic,"demo",event.messageId(),json.writeValueAsBytes(event));
        message.putUserProperty("traceId",event.traceId());
        var result=producer.send(message);
        log.info("MQ sent traceId={} messageId={} brokerMessageId={} status={}",event.traceId(),event.messageId(),result.getMsgId(),result.getSendStatus());
    }
    @PreDestroy public void shutdown() {if(producer!=null)producer.shutdown();if(consumer!=null)consumer.shutdown();}
}
