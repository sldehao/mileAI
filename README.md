# LLM Chat Demo

Java 17+、Spring Boot。通过兼容 Chat Completions 的 API 实现单轮聊天。

## 启动
配置环境变量后运行：
```bash
export LLM_API_KEY="你的密钥"
export LLM_MODEL="gpt-4o-mini"
mvn spring-boot:run
```

## 请求
原 /chat 已替换为 POST /api/chat，接收 JSON：
```bash
curl http://localhost:8080/api/chat -H 'Content-Type: application/json' -d '{"message":"你好，介绍一下 Spring Boot"}'
```

返回包含 reply、model、usage、finishReason。usage 沿用上游的 prompt_tokens、
completion_tokens、total_tokens 字段；上游未提供时可能为空。
finishReason 为 length 时表示可能达到生成上限。

## 配置
- LLM_API_URL：完整接口地址，默认 https://api.openai.com/v1/chat/completions
- LLM_API_KEY：服务端密钥，不要提交到仓库
- LLM_MODEL：模型名
- LLM_TEMPERATURE：默认 0.7；不支持此参数时设为空字符串以省略
- LLM_MAX_COMPLETION_TOKENS：默认 1024，发送 max_completion_tokens；需确认供应商支持
- LLM_CONNECT_TIMEOUT_MS：默认 5000
- LLM_READ_TIMEOUT_MS：默认 60000

消息必须非空，最多 8000 个字符。字符限制不是精确 Token 计数。
API 是模型服务的调用入口；Token 是模型处理文本的单位；上下文窗口限制输入和输出的总预算；
temperature 调整采样随机性，不保证事实正确，也不保证完全可复现。

## 错误与测试
错误统一返回 code、message。非法输入返回 400，未配置密钥返回 503，
上游错误/连接失败/响应格式异常返回 502，网络超时返回 504。
不会向调用方透传供应商错误正文。

运行 mvn test。测试使用模拟上游，不需要真实密钥，不产生模型费用。
Mockito 使用 subclass mock maker，避免依赖 JVM 动态挂载。

## 后续范围
当前仅单轮聊天；多轮历史、精确上下文预算、客服知识库、订单工具调用、
用户鉴权和限流尚未实现。部署到公网前应补齐访问和费用控制。

## 本地 HTTP 代理
应用默认直连。如果本地需要通过 HTTP 代理连接模型服务，在运行配置中设置
LLM_PROXY_URL=http://127.0.0.1:7897（端口以本机代理软件为准）。
修改环境变量后重启服务。上游 HTTP 错误的状态码会记录到服务端日志，不记录密钥或错误正文。

## Spring AI 与客服角色
调用链：ChatController → LargeModelClient → ChatClient → OpenAiChatModel → 模型接口。
使用 Spring AI 的 OpenAI 适配器，LLM_API_URL 仍配置完整的 chat/completions 地址；
模型供应商需要兼容该协议，不能仅凭修改地址适配其他协议。

CUSTOMER_SERVICE_PROMPT 可覆盖客服角色提示词，默认要求中文、澄清问题、不编造业务数据、
不索取密钥，必要时转人工。角色提示词以 system 消息发送，用户输入单独发送。
llm.model、temperature、max-completion-tokens 和超时仍沿用已有环境变量。
温度默认省略，避免不支持此参数的推理模型报错。
目前仍是单轮问答，提示词不会赋予模型真实的订单查询能力。

## Redis 多轮会话
启动 Redis 7 或兼容服务，再启动应用。默认连接 localhost:6379。
环境变量：REDIS_HOST、REDIS_PORT、REDIS_PASSWORD。
请求示例：
```json
{"conversationId":"demo-001","message":"我叫小林，想退一双鞋"}
```
下一次保持 conversationId 不变，发送“我刚才想退什么？”。
省略 conversationId 时自动创建并在响应中返回，后续请求需带上该 ID。
返回原有字段并增加 conversationId。不同 ID 的历史相互隔离。
会话 ID 仅允许 1–64 个字母、数字、下划线或横线。

CHAT_MAX_ROUNDS 默认 5，表示最多携带最近 5 轮完整历史；当前问题另计。
CHAT_CONTEXT_TOKENS 默认 8192，包括 system、历史、当前问题、输出预留及安全余量。
预算使用 UTF-8 字节数加消息开销的保守估算，并非精确 tokenizer。
不足时从最旧的完整轮次开始移除；当前问题仍超预算则返回 400。
CHAT_HISTORY_TTL_SECONDS 默认 86400，成功保存后刷新过期时间。
仅成功回答写入历史；Redis 不可用返回 503，同会话并发请求返回 409。
使用 Redis 锁及原子保存防止覆盖历史；锁最长 3 分钟，超时结果不写入。
Redis 重启后的数据保留取决于 Redis 自身的 AOF/RDB 持久化配置。
当前未实现用户登录，公开部署前必须将会话 ID 绑定已认证用户，不能仅凭 ID 授权访问。

## WebFlux SSE 流式聊天
新增 POST /api/chat/stream，Body 与普通接口一致，返回 text/event-stream。
```bash
curl -N http://localhost:8080/api/chat/stream -H 'Content-Type: application/json' -d '{"conversationId":"demo-001","message":"介绍一下退货流程"}'
```
start 事件提供会话 ID；delta 事件的 JSON text 字段为新增文本，客户端依次追加；
done 表示模型生成与 Redis 历史保存成功；error 表示失败，不能把已接收的片段视为完整答案。
SSE 建立后的错误通过 error 事件传递，不能只根据 HTTP 200 判断成功。
客户端断开或上游失败时不保存半轮回答，锁异步释放或到期自动清理。
浏览器原生 EventSource 不支持此 POST 请求，应使用 fetch + ReadableStream 或支持 SSE 的客户端。
应用使用 WebFlux；同步模型调用与 Redis 操作放到 boundedElastic，流式模型使用 WebClient。
代理环境变量 LLM_PROXY_URL 同时用于普通和流式模型连接。

## 异常治理与测试
- CHAT_REQUESTS_PER_MINUTE：每实例每 60 秒窗口允许的请求数，默认 60。
- CHAT_MAX_CONCURRENT：普通与 SSE 共用的并发上限，默认 8；流式请求占用到结束/取消。
- 超限返回 HTTP 429、RATE_LIMITED、Retry-After；该限流是每实例全局限流，不是按用户限流。
- CHAT_STREAM_TIMEOUT_SECONDS：模型流总超时，默认 120 秒，范围 1–150，防止一直有片段到达而无限等待。
- LLM_READ_TIMEOUT_MS：普通请求读取超时及模型流空闲超时。
- 每个接口请求返回 X-Request-Id。日志只记录路径（无查询参数）、状态、耗时、结束信号、错误码或异常类型，
  不记录请求正文、回答、认证头和上游错误正文。SSE 的 HTTP 200 不代表业务成功，需检查 done/error。
- SSE 超时为 MODEL_TIMEOUT，Redis 错误为 HISTORY_UNAVAILABLE，其他错误为 STREAM_FAILED；
  未知普通接口异常统一 INTERNAL_ERROR，避免内部信息外泄。
- Redis 锁释放失败只记告警，依赖锁过期恢复；不覆盖原始错误。
- mvn test：包含 WebTestClient 接口集成测试、限流、错误脱敏、SSE 分块、
  超时、取消释放锁、不保存半轮以及上下文预算测试。使用模拟依赖，不消耗真实模型额度。
- 多实例部署需要网关或 Redis 共享限流；当前无用户认证与按用户配额。

## WebSocket 聊天（保留 SSE）
连接 ws://localhost:8080/ws/chat（端口以应用启动配置为准）。
Postman 新建 WebSocket Request，连接后发送：
```json
{"type":"chat","requestId":"req-001","conversationId":"demo-001","message":"你好"}
```
返回 JSON 字段：type、requestId、conversationId、text、code。
type 为 start/delta/done/error；delta.text 逐块追加，只有 done 表示生成与历史保存成功。
可省略 conversationId，新 ID 从 start 消息获取；后续请求需携带相同 ID，与普通接口/SSE 共用 Redis 历史。
一次连接只允许一个生成任务，其他请求收到 CONNECTION_BUSY。
requestId 必填，1–64 个字母、数字、横线或下划线；每次生成使用新的 ID。
取消当前任务：
```json
{"type":"cancel","requestId":"req-001"}
```
返回 cancelled 表示已发出取消信号。若回答已经正常完成并保存，取消不撤销已完成历史。
断线会取消当前订阅；取消未完成回答不保存半轮，Redis 清理可能异步完成。
心跳每隔约 30 秒发送 {"type":"ping","requestId":"ping-001"}，服务端回复 pong；
5 分钟无入站消息关闭连接。
每连接每分钟最多接收 60 条消息（包括心跳及取消），最大 32 个连接，
CHAT_WEBSOCKET_MAX_CONNECTIONS 可调整连接上限。
发送缓冲最多 256 个事件，过慢的消费者会终止连接；重连不会自动重放答案，避免自动重发产生重复费用。
当前 HTTP 限流与 WebSocket 限流独立，WebSocket 没有按用户的分布式配额。
现阶段用于本地开发，未实现用户鉴权、会话归属和 Origin 白名单，公网部署前需要补齐。
原 POST /api/chat 和 POST /api/chat/stream 保持可用。

## 浏览器 WebSocket 客户端
启动/重启应用后访问 http://localhost:8080/chat.html（端口按实际启动配置调整）。
点击“连接”后发送问题，页面会逐块显示回答。会话 ID 自动填入，可继续追问，
支持停止生成、断开、新会话和最近通信事件查看。
页面不需要 API 密钥，密钥由服务端配置。
若使用自定义资源目录，确保 Spring Boot 静态资源服务未被禁用。
