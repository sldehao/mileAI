# 人工客服 WebSocket 通知

启用 `mysql-tools` 后，登录用户可连接 `/ws/im?conversationId=会话ID&afterSeq=已收到的最后序号`。连接必须携带登录 Cookie，浏览器 Origin 必须在 `app.web.allowed-origins` 白名单中；生产环境还需设置实际前端域名。默认允许本机 Vite 的 5173 端口，直连 8080 页面时需通过配置追加对应 Origin。

消息发送继续使用 `POST /api/im/conversations/{id}/messages`，接收端 WebSocket 每秒按会话序号读取数据库并推送 JSON：`{"type":"message","message":{...}}`。每次轮询重新校验 Cookie 会话和客服分配关系；退出登录或分配关系撤销后连接关闭。此实现以数据库为数据源，跨实例可用，但属于一秒间隔轮询，不是 RocketMQ 直接推送；在线连接增多时需考虑数据库压力，后续可用广播通知降低轮询频率。

客户端按 `message.id` 去重，按 `seq` 排序并保存最后收到的序号；断线重连时带上 `afterSeq`，或用现有 GET 消息接口补拉。WebSocket 推送不自动设置送达或已读，客户端收到和展示后仍需调用已有 ACK 接口。RocketMQ 消费组是集群消费，不应假设事件会被所有持有连接的实例收到。

React 的“人工客服”页面已接入该通道：输入已分配的对方用户 ID 打开会话；发送使用 HTTP，接收使用 WebSocket。连接断开后自动重连并从当前已收到的最大序号补拉；失败后保持正文不变重试会复用客户端消息 ID。当前页面未自动发送已读 ACK。
