-- IM 消息事务发件箱；与消息在同一事务内写入，供异步发布程序使用。
CREATE TABLE IF NOT EXISTS cs_im_outbox (
 message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY COMMENT 'IM消息UUID，作为事件唯一标识及追踪ID',
 conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '消息所属会话UUID',
 seq BIGINT NOT NULL COMMENT '会话内消息递增序号，供接收端排序和补拉',
 status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT '投递状态：PENDING待发送，SENT已被Broker接收',
 attempts INT NOT NULL DEFAULT 0 COMMENT '发布成功记录次数',
 created_at BIGINT NOT NULL COMMENT '事件创建时间，UTC Unix毫秒时间戳',
 sent_at BIGINT NULL COMMENT 'Broker确认接收时间，UTC Unix毫秒时间戳；未发送为空',
 KEY idx_im_outbox_pending(status,created_at),
 FOREIGN KEY(message_id) REFERENCES cs_im_messages(id)
) ENGINE=InnoDB COMMENT='IM消息事务发件箱：保存待投递及已投递的消息事件';
