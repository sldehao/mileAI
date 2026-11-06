-- 在 customer_service 库执行一次；不修改订单、售后或 RAG 数据。
CREATE TABLE cs_users (
 id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '业务用户ID，对应订单归属及会话用户',
 username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE COMMENT '登录用户名，统一小写且唯一',
 password_hash VARCHAR(256) NOT NULL COMMENT '密码哈希，包含PBKDF2迭代次数、盐和摘要，非明文密码',
 recovery_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '一次性恢复码的SHA-256摘要，成功找回密码后轮换',
 role VARCHAR(16) NOT NULL COMMENT '账号角色：CUSTOMER普通用户，SUPPORT人工客服；AI不是登录角色',
 enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT '账号是否启用：1启用，0禁用',
 failed_logins INT NOT NULL DEFAULT 0 COMMENT '连续错误密码次数，达到阈值后锁定并清零',
 locked_until BIGINT NOT NULL DEFAULT 0 COMMENT '登录锁定截止时间，Unix毫秒时间戳；0表示未锁定',
 created_at BIGINT NOT NULL COMMENT '账号创建时间，Unix毫秒时间戳',
 CONSTRAINT ck_user_role CHECK (role IN ('CUSTOMER','SUPPORT'))
) ENGINE=InnoDB COMMENT='用户账号表：普通用户与人工客服的身份、密码及账号状态';
CREATE TABLE cs_user_sessions (
 token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '登录会话令牌的SHA-256摘要，主键，不保存Cookie原文',
 user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '会话所属业务用户ID，关联用户表',
 csrf_token VARCHAR(64) NOT NULL COMMENT '会话绑定的随机CSRF校验令牌',
 expires_at BIGINT NOT NULL COMMENT '会话到期时间，Unix毫秒时间戳',
 FOREIGN KEY(user_id) REFERENCES cs_users(id),
 INDEX ix_session_owner(user_id), INDEX ix_session_expiry(expires_at)
) ENGINE=InnoDB COMMENT='用户登录会话表：保存会话摘要、CSRF令牌和有效期';
CREATE TABLE cs_support_assignments (
 support_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '人工客服用户ID，业务角色应为SUPPORT',
 customer_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '被分配客户的用户ID，业务角色应为CUSTOMER',
 PRIMARY KEY(support_id,customer_id),
 FOREIGN KEY(support_id) REFERENCES cs_users(id),
 FOREIGN KEY(customer_id) REFERENCES cs_users(id)
) ENGINE=InnoDB COMMENT='人工客服客户分配表：限制客服可查询的客户范围';
