-- Run once in customer_service. No existing business data is changed.
CREATE TABLE cs_workflows (
 id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '工作流任务UUID，同一任务恢复时保持不变',
 user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '任务所属用户ID，用于轨迹查询和恢复授权',
 order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '本次任务查询的订单编号',
 status VARCHAR(32) NOT NULL COMMENT '任务状态：PENDING待执行，RUNNING执行中，SUCCEEDED成功，PARTIAL_SUCCESS部分成功，FAILED失败',
 attempts INT NOT NULL COMMENT '已领取执行权的尝试次数，含首次执行',
 lease_until BIGINT NOT NULL COMMENT '执行租约截止时间，Unix毫秒时间戳；0表示无活动租约',
 token VARCHAR(36) COMMENT '本次执行权令牌，防止旧执行者覆盖新结果；非登录凭据',
 result_json LONGTEXT COMMENT '最近一次完成的流程结果JSON，执行中可能仍为上一轮结果',
 INDEX ix_workflow_owner(user_id)
) ENGINE=InnoDB COMMENT='可恢复订单售后查询任务表：保存执行状态及最近结果';
CREATE TABLE cs_workflow_events (
 id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '轨迹事件自增主键，用于稳定排序',
 workflow_id VARCHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '所属工作流任务UUID',
 attempt INT NOT NULL COMMENT '本事件所属的执行尝试序号',
 tool VARCHAR(64) NOT NULL COMMENT '工具名称，或workflow表示流程级事件',
 phase VARCHAR(32) NOT NULL COMMENT '事件阶段：STARTED开始，FINISHED结束，FAILED流程异常',
 argument VARCHAR(64) COMMENT '工具调用的业务编号，不保存登录或数据库凭据',
 code VARCHAR(64) COMMENT '工具结果码或流程错误码，开始事件可为空',
 event_time BIGINT NOT NULL COMMENT '事件发生时间，Unix毫秒时间戳',
 FOREIGN KEY(workflow_id) REFERENCES cs_workflows(id),
 INDEX ix_workflow_events(workflow_id,id)
) ENGINE=InnoDB COMMENT='工作流工具调用轨迹表：按尝试追加事件用于追溯与恢复';
