-- Run explicitly in a NEW, selected database. No DROP, no fixture INSERTs.
-- MySQL 8.x; existing tables with these names require manual schema review.
CREATE TABLE cs_orders (
  order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '订单编号，唯一业务标识',
  user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '订单所属用户ID，查询时必须校验归属',
  status VARCHAR(32) NOT NULL COMMENT '订单状态：UNPAID待支付，SHIPPED已发货，COMPLETED已完成',
  after_sales_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '当前关联售后单号，可为空；不代表全部历史售后',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '订单最近更新时间，由数据库自动维护',
  UNIQUE KEY uq_order_owner(order_no,user_id),
  CONSTRAINT ck_order_status CHECK (status IN ('UNPAID','SHIPPED','COMPLETED'))
) ENGINE=InnoDB COMMENT='客服订单表：记录订单归属、状态及当前关联售后';
CREATE TABLE cs_after_sales (
  after_sales_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY COMMENT '售后单编号，唯一业务标识',
  order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '关联订单编号',
  user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '售后所属用户ID，须与关联订单归属一致',
  status VARCHAR(32) NOT NULL COMMENT '售后状态：PENDING_REVIEW待审核，PROCESSING处理中，COMPLETED已完成',
  latest_progress VARCHAR(1000) NOT NULL COMMENT '最近处理进度描述，接口返回前对自由文本脱敏',
  next_action VARCHAR(1000) NOT NULL COMMENT '下一步操作说明，来自业务数据',
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '售后最近更新时间，由数据库自动维护',
  CONSTRAINT fk_case_owner FOREIGN KEY(order_no,user_id) REFERENCES cs_orders(order_no,user_id),
  CONSTRAINT ck_case_status CHECK (status IN ('PENDING_REVIEW','PROCESSING','COMPLETED'))
) ENGINE=InnoDB COMMENT='售后单表：记录订单售后申请状态和处理进度';
-- Optional current case pointer; many cases can belong to one order.
ALTER TABLE cs_after_sales ADD UNIQUE KEY uq_case_order(after_sales_no,order_no);
ALTER TABLE cs_orders ADD CONSTRAINT fk_current_case FOREIGN KEY(after_sales_no,order_no)
  REFERENCES cs_after_sales(after_sales_no,order_no);
