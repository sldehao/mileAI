# RocketMQ 异步投递演示

## 真实 IM 事件接入与验收

`im.mq.enabled=true` 启用真实 IM 消息事件发布与消费。调用 IM 发送接口时，消息和 `cs_im_outbox` 在同一 MySQL 事务中保存；后台从发件箱读取并向 RocketMQ 发送，Broker 确认后标记 SENT。消息 ID 同时作为 traceId。消费者核对消息、会话和序号，在 `cs_im_inbox` 以消息 ID 主键记录消费，重复投递不会新增记录。处理失败返回 `RECONSUME_LATER`。收件箱是消费处理记录，不代表接收者已送达或已读，也尚未实现 WebSocket 实时推送。

新环境先依次执行 `sql/im-messages.sql`、`sql/im-outbox.sql`、`sql/im-mq-inbox.sql`；`im-mq-outbox.sql` 仅保留旧文件名指引。脚本不会修改已存在的不同表结构，已有数据库须先核对实际结构。测试需要 MySQL 的 `demo-user-a` 与 `support-a` 账号及其有效分配。

本机启动 RocketMQ 后，使用终端安全输入 MySQL 密码（不要复制到聊天窗口），运行真实集成测试：

```bash
read -s 'BUSINESS_MYSQL_PASSWORD?请输入 MySQL root 密码: '; echo
export BUSINESS_MYSQL_PASSWORD RUN_IM_MQ_INTEGRATION=true
mvn -o -Dtest=ImRocketIntegrationTests test
```

测试先发送并重复提交一条 IM 消息，断言只生成一次；首次消费主动失败，重投后应看到相同 `messageId` 和 `traceId` 的 `attempt=2`，再验证重复处理不会增加收件箱记录。测试会保留两端消息以便查看，属于真实 MySQL 数据。测试开关 `im.mq.test-fail-first` 默认关闭，仅供验收，正式运行不要打开。

2026-11-13 本机验收通过：消息及追踪 ID `597f9014-81fa-498e-9e21-0da20a46bfeb`，会话序号 2；首次消费失败后第二次成功，重复消费检查通过。之前调试产生的序号 1 测试消息也保留在数据库。

本示例使用 RocketMQ Java 客户端 5.3.1 的经典生产者与 PushConsumer API。它与真实 IM 消息流程独立，启动时发送一条模拟消息。默认关闭，通过 `--demo.mq.enabled=true` 开启。

## 准备

可在工程目录启动本地独立容器（会拉取镜像，保留已有容器和数据）：

```bash
docker compose -f compose.rocketmq.yml up -d
docker compose -f compose.rocketmq.yml ps
```

如果端口 9876、10909 或 10911 已被占用，请先检查现有服务，不要直接关闭或删除。配置面向运行在宿主机上的应用，Broker 向客户端通告 127.0.0.1；如果应用也放进容器，则需要调整通告地址及端口配置。

启动可从应用访问的 RocketMQ NameServer 与 Broker，创建普通消息 Topic `im_delivery_demo`（或配置 Broker 自动创建 Topic）。NameServer 默认地址为 `127.0.0.1:9876`；Broker 必须向客户端通告本机可访问的地址。使用 Docker 时注意容器通告地址不能是宿主机不可达的容器内部地址。

原有应用依赖配置就绪后启动：

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments='--demo.mq.enabled=true --demo.mq.nameserver=127.0.0.1:9876'
```

若工程没有 Maven Wrapper，则将 `./mvnw` 换成本机 `mvn`。可通过 `--demo.mq.topic=实际Topic` 修改 Topic。生产者和消费者使用固定组名；同时运行多个实例时消费者处于同一消费组，由 Broker 分配消息。

## 验收

1. 日志 `MQ sent` 中记录 `traceId`、业务 `messageId`、Broker 消息 ID 和发送状态。
2. 首次消费显示 `attempt=1`，示例主动抛出异常并返回 `RECONSUME_LATER`。
3. Broker 延迟重投后，日志应出现相同 `traceId`、`messageId` 的 `attempt=2` 和 `MQ consumed`。重试间隔由 Broker 决定，并非立即执行。
4. 设置最多重试 3 次，超出后进入该消费组的死信队列；本例默认第二次成功。

RocketMQ 通常提供至少一次投递，消费端仍必须按业务消息 ID 做持久化幂等。当前示例的处理动作仅为日志，没有业务副作用，也没有实现持久化幂等表。发送成功表示 Broker 接收成功，不代表消费者处理成功。实际接入 IM 时应考虑事务 Outbox 等机制处理数据库提交与消息投递之间的不一致；本示例未解决这一问题。
