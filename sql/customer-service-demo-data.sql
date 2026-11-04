-- Run once, AFTER customer-service.sql, in the selected customer_service database.
-- Synthetic learning records, persisted in MySQL. Application never reads this file.
-- No overwrite/upsert: duplicate keys fail. Client must stop on errors; do not use --force.
START TRANSACTION;
INSERT INTO cs_orders(order_no,user_id,status,after_sales_no) VALUES
('DEMO-ORDER-001','demo-user-a','SHIPPED',NULL),
('DEMO-ORDER-002','demo-user-a','UNPAID',NULL),
('DEMO-ORDER-003','demo-user-b','COMPLETED',NULL),
('DEMO-ORDER-004','demo-user-a','COMPLETED',NULL);
INSERT INTO cs_after_sales(after_sales_no,order_no,user_id,status,latest_progress,next_action) VALUES
('DEMO-AS-001','DEMO-ORDER-001','demo-user-a','PROCESSING','申请已受理，正在审核','等待审核结果'),
('DEMO-AS-002','DEMO-ORDER-004','demo-user-a','PENDING_REVIEW','补充材料已提交','等待客服核实'),
('DEMO-AS-003','DEMO-ORDER-003','demo-user-b','COMPLETED','售后处理完成','无需操作');
UPDATE cs_orders SET after_sales_no='DEMO-AS-001' WHERE order_no='DEMO-ORDER-001' AND user_id='demo-user-a';
UPDATE cs_orders SET after_sales_no='DEMO-AS-002' WHERE order_no='DEMO-ORDER-004' AND user_id='demo-user-a';
UPDATE cs_orders SET after_sales_no='DEMO-AS-003' WHERE order_no='DEMO-ORDER-003' AND user_id='demo-user-b';
COMMIT;
