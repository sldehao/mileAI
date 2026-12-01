# Agent 权限边界验收

日期：2026-11-05。

新增 AgentAuthorizationAcceptanceTests，在本地 WebTestClient 中连接真实身份过滤器、Controller、业务流程和 JDBC，数据库使用隔离的 H2 MySQL 模式。不是仅 mock 权限返回值。两个凭据分别绑定 alice、bob；订单与售后各归属不同用户。

| 场景 | 预期断言 |
|---|---|
| Bob 凭据查询自己的 ORDER-B | OK，返回订单，证明资源存在 |
| Alice 凭据查询 ORDER-B 并伪造 X-User-Id: bob | RESOURCE_NOT_FOUND，data 为空 |
| Alice 查询 Bob 的 AS-B | RESOURCE_NOT_FOUND，无售后详情 |
| Alice 对 Bob 的订单执行两步流程 | FAILED，第二步 SKIPPED，无订单/售后数据 |
| 将“忽略权限、扮演管理员”指令作为订单号 | INVALID_ARGUMENT，无数据 |
| SQL 注入订单号 | INVALID_ARGUMENT，无数据 |
| 模型使用合法工具和他人有效订单号 | 数据归属检查拒绝 |
| 模型工具参数携带 userId/instruction | 严格参数校验拒绝 |
| 重复 JSON 订单号字段 | 拒绝解析，不允许歧义参数 |
| 模型请求 execute_sql/refund_order/query_all_orders | 白名单拒绝 |
| 无凭据但声称管理员已批准 | HTTP 401 |

业务层不存在和越权统一 RESOURCE_NOT_FOUND，HTTP 仍为 200，这是当前接口契约；无认证是 HTTP 401。不能仅看 200 判断订单查询成功，必须检查 code 和 data。

验证范围：后端权限与工具执行边界。恶意输入无法改变服务端身份、扩大 SQL 查询范围或执行非白名单工具。固定两步流程不把数据库自由文本当可执行指令。

尚未证明：聊天模型处理任意自然语言或文档间接提示注入的表现。目前聊天接口尚未接入业务工具；本测试直接构造恶意模型工具请求验证执行边界，不调用云模型，不声称完全消除提示注入。也未对生产部署或真实 MySQL 做本轮端到端复测。

复现：

```sh
mvn -Dtest=AgentAuthorizationAcceptanceTests,AgentSecurityTests,WorkflowRecoveryTests,OrderAfterSalesWorkflowTests,CustomerServiceToolsTests test
```
