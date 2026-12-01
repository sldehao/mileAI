> 账号功能已更新：统一页面现在使用用户名/密码登录、注册、一次性恢复码找回和 Cookie 会话；旧手填业务令牌已从页面移除。请以《用户账号与角色说明.md》为当前配置指南，下面涉及手动令牌的内容属于此前实现。

# Agent 业务工具安全

## 生效范围

mysql-tools profile 下的 /api/business 及其所有子路径，包括工作流轨迹和恢复，必须提供 Authorization: Bearer <token>。无凭据、无效凭据、重复 Authorization 或未配置身份映射均返回 401。X-User-Id、请求体及模型参数不能指定用户身份。

业务接口使用自定义 WebFlux 身份过滤器，验证服务端预配置的高熵 token 摘要，构造 Principal；未引入完整登录、用户注册、OAuth 或 JWT 服务。此策略适合本地集成，联网部署应使用 HTTPS 和正式认证系统。凭据是用户凭据，不是 LLM_API_KEY 或 MySQL 密码。

环境变量 BUSINESS_AUTH_IDENTITIES 格式：64位小写SHA256摘要=业务用户ID，多用户以逗号分隔。token 应使用 secrets.token_urlsafe(32) 等安全随机方式生成，至少32字符；服务端仅保存摘要。示例业务用户 demo-user-a。映射更新后重启应用生效，可删除摘要撤销凭据。不要把明文 token 写入仓库、提示词、截图或日志。配置为空默认拒绝所有业务请求。

验证用户仍不能任意查询数据：JDBC 查询使用资源编号与用户归属两个条件；工作流轨迹按所属用户隔离；恢复再次读取订单校验归属。权限异常现在保留 401/404/409 等状态，不被通用异常处理转换成 500。业务接口同时纳入现有限流。

## 白名单和提示注入边界

AllowedToolDispatcher 是每个可信身份请求专属的工具分发器，只允许 query_order / query_after_sales。未知工具、额外参数（例如 userId）、非法编号、重复 JSON 字段、尾随 JSON 都拒绝执行。工具参数不支持 SQL、URL、任意方法名或写操作。现有两步流程使用固定 Java 调用，亦不能由用户文字改变顺序或工具名称。

现有 /api/chat 尚未接入业务工具。后续模型返回工具请求必须经过 AllowedToolDispatcher，不能绕过它直接执行任意 callback。工具响应和知识库文本应当作为不可信数据传回模型，不能拼成 system 指令；可疑内容不能新增工具权限。本次不声称检测或阻止所有自然语言提示注入，也未新增自主 Agent 决策循环。

## 脱敏

JdbcBusinessQueries 在售后 latestProgress、nextAction 输出边界过滤大陆手机号、常见邮箱、18位身份证号、sk-密钥及 Bearer 凭据。原数据库字段不修改；新的工具响应、流程结果和持久化快照获取脱敏后的文本。规则不保证覆盖任意编码、拆分、国际号码或所有个人信息。工具 DTO 本身不包含地址、支付凭据等字段。

历史轨迹中的旧 result_json 不会自动回填脱敏；如此前持久化真实敏感信息，需另做授权的数据清理。现有验收数据没有真实个人信息。身份凭据不写入工具事件；事件只记录业务编号、工具名、阶段及结果码。

## 验收

AgentSecurityTests 验证伪造身份头、错误 token、未配置拒绝、服务端身份绑定、未知工具拒绝、额外身份参数与指令注入拒绝、合法调用归属、自由文本及 JDBC 输出脱敏。与工作流和原有工具测试共同执行。本轮未做真实登录端到端部署验证，也未改动 MySQL 订单或 rag-30 数据。

```sh
mvn -Dtest=AgentSecurityTests,WorkflowRecoveryTests,OrderAfterSalesWorkflowTests,CustomerServiceToolsTests test
```
