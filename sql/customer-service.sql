-- Run explicitly in a NEW, selected database. No DROP, no fixture INSERTs.
-- MySQL 8.x; existing tables with these names require manual schema review.
CREATE TABLE cs_orders (
  order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  status VARCHAR(32) NOT NULL,
  after_sales_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  UNIQUE KEY uq_order_owner(order_no,user_id),
  CONSTRAINT ck_order_status CHECK (status IN ('UNPAID','SHIPPED','COMPLETED'))
) ENGINE=InnoDB;
CREATE TABLE cs_after_sales (
  after_sales_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
  order_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  user_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  status VARCHAR(32) NOT NULL,
  latest_progress VARCHAR(1000) NOT NULL,
  next_action VARCHAR(1000) NOT NULL,
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT fk_case_owner FOREIGN KEY(order_no,user_id) REFERENCES cs_orders(order_no,user_id),
  CONSTRAINT ck_case_status CHECK (status IN ('PENDING_REVIEW','PROCESSING','COMPLETED'))
) ENGINE=InnoDB;
-- Optional current case pointer; many cases can belong to one order.
ALTER TABLE cs_after_sales ADD UNIQUE KEY uq_case_order(after_sales_no,order_no);
ALTER TABLE cs_orders ADD CONSTRAINT fk_current_case FOREIGN KEY(after_sales_no,order_no)
  REFERENCES cs_after_sales(after_sales_no,order_no);
