-- 在 customer_service 库执行一次；不修改订单、售后或 RAG 数据。
CREATE TABLE cs_users (
 id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
 username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
 password_hash VARCHAR(256) NOT NULL,
 recovery_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 role VARCHAR(16) NOT NULL,
 enabled BOOLEAN NOT NULL DEFAULT TRUE,
 failed_logins INT NOT NULL DEFAULT 0,
 locked_until BIGINT NOT NULL DEFAULT 0,
 created_at BIGINT NOT NULL,
 CONSTRAINT ck_user_role CHECK (role IN ('CUSTOMER','SUPPORT'))
) ENGINE=InnoDB;
CREATE TABLE cs_user_sessions (
 token_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 csrf_token VARCHAR(64) NOT NULL,
 expires_at BIGINT NOT NULL,
 FOREIGN KEY(user_id) REFERENCES cs_users(id),
 INDEX ix_session_owner(user_id), INDEX ix_session_expiry(expires_at)
) ENGINE=InnoDB;
CREATE TABLE cs_support_assignments (
 support_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 customer_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 PRIMARY KEY(support_id,customer_id),
 FOREIGN KEY(support_id) REFERENCES cs_users(id),
 FOREIGN KEY(customer_id) REFERENCES cs_users(id)
) ENGINE=InnoDB;
