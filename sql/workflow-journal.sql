-- Run once in customer_service. No existing business data is changed.
CREATE TABLE cs_workflows (
 id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
 user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
 order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 status VARCHAR(32) NOT NULL,
 attempts INT NOT NULL,
 lease_until BIGINT NOT NULL,
 token VARCHAR(36),
 result_json LONGTEXT,
 INDEX ix_workflow_owner(user_id)
) ENGINE=InnoDB;
CREATE TABLE cs_workflow_events (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,
 workflow_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 attempt INT NOT NULL,
 tool VARCHAR(64) NOT NULL,
 phase VARCHAR(32) NOT NULL,
 argument VARCHAR(64),
 code VARCHAR(64),
 event_time BIGINT NOT NULL,
 FOREIGN KEY(workflow_id) REFERENCES cs_workflows(id),
 INDEX ix_workflow_events(workflow_id,id)
) ENGINE=InnoDB;
