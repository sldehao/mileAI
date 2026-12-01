-- 仅为现有 customer_service 表和字段补充中文注释，基于 SHOW CREATE TABLE 保留完整字段定义。
USE customer_service;

ALTER TABLE `cs_after_sales`
  MODIFY COLUMN `after_sales_no` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '售后单编号，唯一业务标识',
  MODIFY COLUMN `order_no` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '关联订单编号',
  MODIFY COLUMN `user_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '售后所属用户ID，须与关联订单归属一致',
  MODIFY COLUMN `status` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '售后状态：PENDING_REVIEW待审核，PROCESSING处理中，COMPLETED已完成',
  MODIFY COLUMN `latest_progress` varchar(1000) COLLATE utf8mb4_bin NOT NULL COMMENT '最近处理进度描述，接口返回前对自由文本脱敏',
  MODIFY COLUMN `next_action` varchar(1000) COLLATE utf8mb4_bin NOT NULL COMMENT '下一步操作说明，来自业务数据',
  MODIFY COLUMN `updated_at` timestamp(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '售后最近更新时间，由数据库自动维护',
  COMMENT = '售后单表：记录订单售后申请状态和处理进度';

ALTER TABLE `cs_orders`
  MODIFY COLUMN `order_no` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '订单编号，唯一业务标识',
  MODIFY COLUMN `user_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '订单所属用户ID，查询时必须校验归属',
  MODIFY COLUMN `status` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '订单状态：UNPAID待支付，SHIPPED已发货，COMPLETED已完成',
  MODIFY COLUMN `after_sales_no` varchar(64) CHARACTER SET ascii COLLATE ascii_bin DEFAULT NULL COMMENT '当前关联售后单号，可为空；不代表全部历史售后',
  MODIFY COLUMN `updated_at` timestamp(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '订单最近更新时间，由数据库自动维护',
  COMMENT = '客服订单表：记录订单归属、状态及当前关联售后';

ALTER TABLE `cs_support_assignments`
  MODIFY COLUMN `support_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '人工客服用户ID，业务角色应为SUPPORT',
  MODIFY COLUMN `customer_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '被分配客户的用户ID，业务角色应为CUSTOMER',
  COMMENT = '人工客服客户分配表：限制客服可查询的客户范围';

ALTER TABLE `cs_user_sessions`
  MODIFY COLUMN `token_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '登录会话令牌的SHA-256摘要，主键，不保存Cookie原文',
  MODIFY COLUMN `user_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '会话所属业务用户ID，关联用户表',
  MODIFY COLUMN `csrf_token` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '会话绑定的随机CSRF校验令牌',
  MODIFY COLUMN `expires_at` bigint(20) NOT NULL COMMENT '会话到期时间，Unix毫秒时间戳',
  COMMENT = '用户登录会话表：保存会话摘要、CSRF令牌和有效期';

ALTER TABLE `cs_users`
  MODIFY COLUMN `id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '业务用户ID，对应订单归属及会话用户',
  MODIFY COLUMN `username` varchar(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '登录用户名，统一小写且唯一',
  MODIFY COLUMN `password_hash` varchar(256) COLLATE utf8mb4_bin NOT NULL COMMENT '密码哈希，包含PBKDF2迭代次数、盐和摘要，非明文密码',
  MODIFY COLUMN `recovery_hash` char(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '一次性恢复码的SHA-256摘要，成功找回密码后轮换',
  MODIFY COLUMN `role` varchar(16) COLLATE utf8mb4_bin NOT NULL COMMENT '账号角色：CUSTOMER普通用户，SUPPORT人工客服；AI不是登录角色',
  MODIFY COLUMN `enabled` tinyint(1) NOT NULL DEFAULT '1' COMMENT '账号是否启用：1启用，0禁用',
  MODIFY COLUMN `failed_logins` int(11) NOT NULL DEFAULT '0' COMMENT '连续错误密码次数，达到阈值后锁定并清零',
  MODIFY COLUMN `locked_until` bigint(20) NOT NULL DEFAULT '0' COMMENT '登录锁定截止时间，Unix毫秒时间戳；0表示未锁定',
  MODIFY COLUMN `created_at` bigint(20) NOT NULL COMMENT '账号创建时间，Unix毫秒时间戳',
  COMMENT = '用户账号表：普通用户与人工客服的身份、密码及账号状态';

ALTER TABLE `cs_workflow_events`
  MODIFY COLUMN `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '轨迹事件自增主键，用于稳定排序',
  MODIFY COLUMN `workflow_id` varchar(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '所属工作流任务UUID',
  MODIFY COLUMN `attempt` int(11) NOT NULL COMMENT '本事件所属的执行尝试序号',
  MODIFY COLUMN `tool` varchar(64) COLLATE utf8mb4_bin NOT NULL COMMENT '工具名称，或workflow表示流程级事件',
  MODIFY COLUMN `phase` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '事件阶段：STARTED开始，FINISHED结束，FAILED流程异常',
  MODIFY COLUMN `argument` varchar(64) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '工具调用的业务编号，不保存登录或数据库凭据',
  MODIFY COLUMN `code` varchar(64) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '工具结果码或流程错误码，开始事件可为空',
  MODIFY COLUMN `event_time` bigint(20) NOT NULL COMMENT '事件发生时间，Unix毫秒时间戳',
  COMMENT = '工作流工具调用轨迹表：按尝试追加事件用于追溯与恢复';

ALTER TABLE `cs_workflows`
  MODIFY COLUMN `id` varchar(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '工作流任务UUID，同一任务恢复时保持不变',
  MODIFY COLUMN `user_id` varchar(128) COLLATE utf8mb4_bin NOT NULL COMMENT '任务所属用户ID，用于轨迹查询和恢复授权',
  MODIFY COLUMN `order_no` varchar(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '本次任务查询的订单编号',
  MODIFY COLUMN `status` varchar(32) COLLATE utf8mb4_bin NOT NULL COMMENT '任务状态：PENDING待执行，RUNNING执行中，SUCCEEDED成功，PARTIAL_SUCCESS部分成功，FAILED失败',
  MODIFY COLUMN `attempts` int(11) NOT NULL COMMENT '已领取执行权的尝试次数，含首次执行',
  MODIFY COLUMN `lease_until` bigint(20) NOT NULL COMMENT '执行租约截止时间，Unix毫秒时间戳；0表示无活动租约',
  MODIFY COLUMN `token` varchar(36) COLLATE utf8mb4_bin DEFAULT NULL COMMENT '本次执行权令牌，防止旧执行者覆盖新结果；非登录凭据',
  MODIFY COLUMN `result_json` longtext COLLATE utf8mb4_bin COMMENT '最近一次完成的流程结果JSON，执行中可能仍为上一轮结果',
  COMMENT = '可恢复订单售后查询任务表：保存执行状态及最近结果';
