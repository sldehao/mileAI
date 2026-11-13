-- 仅修复本地现有发件箱的中文注释，保留数据、类型、字符集、索引和约束。
ALTER TABLE cs_im_outbox COMMENT='IM消息事务发件箱：保存待投递及已投递的消息事件';
ALTER TABLE cs_im_outbox
  MODIFY message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'IM消息UUID，作为事件唯一标识及追踪ID',
  MODIFY conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '消息所属会话UUID',
  MODIFY seq BIGINT NOT NULL COMMENT '会话内消息递增序号，供接收端排序和补拉',
  MODIFY status VARCHAR(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT 'PENDING' COMMENT '投递状态：PENDING待发送，SENT已被Broker接收',
  MODIFY attempts INT NOT NULL DEFAULT 0 COMMENT '发布成功记录次数',
  MODIFY created_at BIGINT NOT NULL COMMENT '事件创建时间，UTC Unix毫秒时间戳',
  MODIFY sent_at BIGINT NULL DEFAULT NULL COMMENT 'Broker确认接收时间，UTC Unix毫秒时间戳；未发送为空';
