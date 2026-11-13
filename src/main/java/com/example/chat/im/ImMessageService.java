package com.example.chat.im;

import com.example.chat.account.AccountService.Identity;
import com.example.chat.business.JdbcBusinessQueries.Connections;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatusCode;
import java.sql.*;
import java.util.*;

/** 消息可靠性核心：会话锁串行分配序号，唯一约束兜底幂等，接收方ACK单调更新。 */
@Service
@Profile("mysql-tools")
public class ImMessageService {
    public record Conversation(String id,String customerId,String supportId,long lastSeq) {}
    public record Message(String id,String conversationId,String senderId,String clientMessageId,long seq,
                          String content,String status,long createdAt,Long deliveredAt,Long readAt) {}
    public record Sent(Message message,boolean duplicate) {}
    private final Connections db;
    public ImMessageService(Connections db){this.db=db;}
    private static ResponseStatusException error(int status,String message){return new ResponseStatusException(HttpStatusCode.valueOf(status),message);}
    private static void id(String value){if(value==null||!value.matches("[A-Za-z0-9_-]{1,128}"))throw error(400,"编号格式无效");}

    /** 对已有客服分配建立会话；不允许客户端指定自己的身份或自动分配客服。 */
    public Conversation open(Identity user,String peerId) {
        id(peerId);
        String customer="CUSTOMER".equals(user.role())?user.userId():peerId;
        String support="SUPPORT".equals(user.role())?user.userId():peerId;
        try(var c=db.open()) {
            c.setAutoCommit(false);
            try {
                assignment(c,customer,support);
                try(var s=c.prepareStatement("INSERT INTO cs_im_conversations(id,customer_id,support_id,last_seq,created_at) VALUES(?,?,?,0,?) ON DUPLICATE KEY UPDATE last_seq=last_seq")) {
                    s.setString(1,UUID.randomUUID().toString());s.setString(2,customer);s.setString(3,support);s.setLong(4,System.currentTimeMillis());s.executeUpdate();
                }
                Conversation result;
                try(var s=c.prepareStatement("SELECT id,customer_id,support_id,last_seq FROM cs_im_conversations WHERE customer_id=? AND support_id=?")) {
                    s.setString(1,customer);s.setString(2,support);try(var r=s.executeQuery()){r.next();result=conversation(r);}
                }
                c.commit();return result;
            }finally{c.rollback();}
        }catch(SQLException e){throw error(503,"IM数据库暂不可用");}
    }
    /** 锁定同一会话后先查重再分配序号；重复请求不消耗序号。 */
    public Sent send(Identity user,String conversationId,String clientId,String content) {
        id(conversationId);
        if(clientId==null||!clientId.matches("[A-Za-z0-9_-]{1,64}")||content==null||content.isBlank()||content.length()>8000)throw error(400,"消息ID或正文无效");
        try(var c=db.open()) {
            c.setAutoCommit(false);
            try {
                var room=authorize(c,user,conversationId);
                try(var s=c.prepareStatement("SELECT * FROM cs_im_messages WHERE conversation_id=? AND sender_id=? AND client_message_id=?")) {
                    s.setString(1,conversationId);s.setString(2,user.userId());s.setString(3,clientId);
                    try(var r=s.executeQuery()){if(r.next()) {
                        var old=message(r);if(!old.content().equals(content))throw error(409,"同一消息ID不能更改正文");
                        c.commit();return new Sent(old,true);
                    }}
                }
                long seq=Math.addExact(room.lastSeq(),1),now=System.currentTimeMillis();String messageId=UUID.randomUUID().toString();
                try(var s=c.prepareStatement("INSERT INTO cs_im_messages(id,conversation_id,sender_id,client_message_id,seq,content,status,created_at) VALUES(?,?,?,?,?,?,'ACCEPTED',?)")) {
                    s.setString(1,messageId);s.setString(2,conversationId);s.setString(3,user.userId());s.setString(4,clientId);s.setLong(5,seq);s.setString(6,content);s.setLong(7,now);s.executeUpdate();
                }
                try(var s=c.prepareStatement("UPDATE cs_im_conversations SET last_seq=? WHERE id=?")){s.setLong(1,seq);s.setString(2,conversationId);s.executeUpdate();}
                // 消息和待投递事件共同提交，避免消息已保存但事件丢失。
                try(var s=c.prepareStatement("INSERT INTO cs_im_outbox(message_id,conversation_id,seq,status,attempts,created_at) VALUES(?,?,?,'PENDING',0,?)")) {
                    s.setString(1,messageId);s.setString(2,conversationId);s.setLong(3,seq);s.setLong(4,now);s.executeUpdate();
                }
                c.commit();return new Sent(new Message(messageId,conversationId,user.userId(),clientId,seq,content,"ACCEPTED",now,null,null),false);
            }finally{c.rollback();}
        }catch(SQLException e){throw error(503,"消息未确认保存，请使用原消息ID重试");}
    }
    /** 接收方按消息ID确认；READ可直接补齐DELIVERED，重复及迟到ACK不会回退状态。 */
    public Message ack(Identity user,String roomId,String messageId,String status) {
        id(roomId);id(messageId);
        if(!Set.of("DELIVERED","READ").contains(status==null?"":status))throw error(400,"ACK状态必须为DELIVERED或READ");
        try(var c=db.open()) {
            c.setAutoCommit(false);
            try {
                authorize(c,user,roomId);Message old=find(c,roomId,messageId);
                if(old.senderId().equals(user.userId()))throw error(403,"发送者不能确认自己的消息已送达或已读");
                long now=System.currentTimeMillis();
                try(var s=c.prepareStatement("UPDATE cs_im_messages SET status=?,delivered_at=?,read_at=? WHERE id=? AND conversation_id=?")) {
                    s.setString(1,"READ".equals(old.status())||"READ".equals(status)?"READ":"DELIVERED");
                    s.setLong(2,old.deliveredAt()==null?now:old.deliveredAt());
                    Long read=old.readAt()!=null?old.readAt():"READ".equals(status)?now:null;
                    if(read==null)s.setNull(3,Types.BIGINT);else s.setLong(3,read);
                    s.setString(4,messageId);s.setString(5,roomId);s.executeUpdate();
                }
                Message result=find(c,roomId,messageId);c.commit();return result;
            }finally{c.rollback();}
        }catch(SQLException e){throw error(503,"ACK保存失败，请重试");}
    }
    /** 按会话序号补拉；客户端以服务端消息ID去重、seq排序，不依赖本机时钟。 */
    public List<Message> list(Identity user,String roomId,long afterSeq,int limit) {
        id(roomId);if(afterSeq<0||limit<1||limit>100)throw error(400,"分页参数无效");
        try(var c=db.open()) {
            c.setAutoCommit(false);
            try {
                authorize(c,user,roomId);List<Message> result=new ArrayList<>();
                try(var s=c.prepareStatement("SELECT * FROM cs_im_messages WHERE conversation_id=? AND seq>? ORDER BY seq LIMIT ?")) {
                    s.setString(1,roomId);s.setLong(2,afterSeq);s.setInt(3,limit);try(var r=s.executeQuery()){while(r.next())result.add(message(r));}
                }
                c.commit();return List.copyOf(result);
            }finally{c.rollback();}
        }catch(SQLException e){throw error(503,"消息读取失败");}
    }
    private Conversation authorize(Connection c,Identity user,String roomId)throws SQLException {
        try(var s=c.prepareStatement("SELECT id,customer_id,support_id,last_seq FROM cs_im_conversations WHERE id=? FOR UPDATE")) {
            s.setString(1,roomId);try(var r=s.executeQuery()) {
                if(!r.next())throw error(404,"会话不可访问");var room=conversation(r);
                if(!("CUSTOMER".equals(user.role())&&room.customerId().equals(user.userId()))&&!("SUPPORT".equals(user.role())&&room.supportId().equals(user.userId())))throw error(404,"会话不可访问");
                assignment(c,room.customerId(),room.supportId());return room;
            }
        }
    }
    private void assignment(Connection c,String customer,String support)throws SQLException {
        try(var s=c.prepareStatement("SELECT a.customer_id FROM cs_support_assignments a JOIN cs_users u ON u.id=a.customer_id JOIN cs_users v ON v.id=a.support_id WHERE a.customer_id=? AND a.support_id=? AND u.enabled=TRUE AND v.enabled=TRUE AND u.role='CUSTOMER' AND v.role='SUPPORT'")) {
            s.setString(1,customer);s.setString(2,support);try(var r=s.executeQuery()){if(!r.next())throw error(403,"没有有效的客服分配关系");}
        }
    }
    private Conversation conversation(ResultSet r)throws SQLException{return new Conversation(r.getString("id"),r.getString("customer_id"),r.getString("support_id"),r.getLong("last_seq"));}
    private Message find(Connection c,String room,String id)throws SQLException {
        try(var s=c.prepareStatement("SELECT * FROM cs_im_messages WHERE conversation_id=? AND id=?")){s.setString(1,room);s.setString(2,id);try(var r=s.executeQuery()){if(!r.next())throw error(404,"消息不存在");return message(r);}}
    }
    private Message message(ResultSet r)throws SQLException{return new Message(r.getString("id"),r.getString("conversation_id"),r.getString("sender_id"),r.getString("client_message_id"),r.getLong("seq"),r.getString("content"),r.getString("status"),r.getLong("created_at"),r.getObject("delivered_at",Long.class),r.getObject("read_at",Long.class));}
}
