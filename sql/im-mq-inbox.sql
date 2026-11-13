CREATE TABLE IF NOT EXISTS cs_im_inbox (
 message_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY COMMENT '已消费IM消息UUID，同时作为事件追踪ID和幂等键',
 conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '消息所属IM会话UUID',
 seq BIGINT NOT NULL COMMENT '会话内消息递增序号，用于排序与补拉',
 consumed_at BIGINT NOT NULL COMMENT '首次成功消费时间，UTC Unix毫秒时间戳',
 FOREIGN KEY(message_id) REFERENCES cs_im_messages(id)
) ENGINE=InnoDB COMMENT='IM消息消费收件箱：持久化已处理事件并防止重复消费';
