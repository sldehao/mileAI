-- 在已有 customer_service 数据库执行；不删除、不覆盖现有数据。
CREATE TABLE IF NOT EXISTS cs_im_conversations (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '服务端生成的会话UUID',
 customer_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '普通用户ID，关联用户表',
 support_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '人工客服用户ID，关联用户表；每次访问还需校验当前分配关系',
 last_seq BIGINT NOT NULL DEFAULT 0 COMMENT '会话内最后已分配的消息序号，从1递增；事务回滚不占号',
 created_at BIGINT NOT NULL COMMENT '会话创建时间，UTC Unix毫秒时间戳',
 UNIQUE KEY uq_im_pair(customer_id,support_id),
 FOREIGN KEY(customer_id) REFERENCES cs_users(id),
 FOREIGN KEY(support_id) REFERENCES cs_users(id)
) ENGINE=InnoDB COMMENT='人工客服IM会话表：保存会话成员及事务内消息序号';
CREATE TABLE IF NOT EXISTS cs_im_messages (
 id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '服务端消息UUID；重复发送返回相同ID',
 conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '消息所属IM会话UUID',
 sender_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '发送者用户ID，从服务端登录身份取得',
 client_message_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端生成并在重试中复用的幂等消息ID，唯一范围为会话和发送者',
 seq BIGINT NOT NULL COMMENT '会话内递增序号，按服务端事务取得会话锁的先后排序，非客户端时间顺序',
 content TEXT NOT NULL COMMENT '消息正文，明文存储；客户端需按纯文本展示，避免提交密码等敏感信息',
 status VARCHAR(16) NOT NULL DEFAULT 'ACCEPTED' COMMENT '状态：ACCEPTED已持久化，DELIVERED接收方确认收到，READ接收方确认已读；只允许前进',
 created_at BIGINT NOT NULL COMMENT '服务端接收时间，UTC Unix毫秒时间戳',
 delivered_at BIGINT NULL COMMENT '接收方首次确认收到时间，UTC Unix毫秒时间戳；未确认则为空',
 read_at BIGINT NULL COMMENT '接收方首次确认已读时间，UTC Unix毫秒时间戳；未确认则为空',
 UNIQUE KEY uq_im_retry(conversation_id,sender_id,client_message_id),
 UNIQUE KEY uq_im_sequence(conversation_id,seq),
 FOREIGN KEY(conversation_id) REFERENCES cs_im_conversations(id),
 FOREIGN KEY(sender_id) REFERENCES cs_users(id),
 CONSTRAINT ck_im_status CHECK(status IN ('ACCEPTED','DELIVERED','READ'))
) ENGINE=InnoDB COMMENT='人工客服IM消息表：幂等发送、会话内排序和接收方ACK状态';

-- 两项查询均应返回0行；核验实际元数据中的中文注释。
SELECT TABLE_NAME FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('cs_im_conversations','cs_im_messages') AND TABLE_COMMENT='';
SELECT TABLE_NAME,COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME IN ('cs_im_conversations','cs_im_messages') AND COLUMN_COMMENT='';
