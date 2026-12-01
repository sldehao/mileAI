# React 客服前端（第一阶段）

Vite + React + TypeScript。现已实现登录页、认证状态、响应式工作台、聊天列表、消息组件和会话切换。注册、找回密码仍可通过既有 `/chat.html` 完成。

## 本地启动

需要 Node.js 22.12+（当前本机 22.18）。两个终端分别启动：

```bash
# 终端一：原工程后端，需要配置好本地 MySQL
cd /Users/nan/workspace/project/ai
sh scripts/start-local.sh

# 终端二：前端
cd /Users/nan/workspace/project/ai/frontend
npm install
npm run dev
```

浏览器打开 http://127.0.0.1:5173 。登录使用已有业务账号，不是 MySQL 账号或模型 API 密钥。

默认代理后端 http://127.0.0.1:8080。需要调整时复制 `.env.example` 为 `.env.local`，修改 `BACKEND_URL` 后重启 Vite。前端不需要、也不得配置 `LLM_API_KEY`。

```bash
npm run build
```

构建产物在 `dist/`。上线时应为静态页面和 `/api`、`/ws` 配置同源反向代理。`vite preview` 仅用于查看构建产物，未配置后端代理，不能用其验证登录。

## 组件与 Hooks

- `src/App.tsx`：根据认证状态显示加载页、登录页或布局，并根据 URL 切换工作台页面。
- `src/pages/LoginPage.tsx`：受控用户名/密码表单、密码显示切换、提交中与失败提示。
- `src/pages/DashboardPage.tsx`：服务概览和现有客服入口，不展示伪造统计。
- `src/components/AppLayout.tsx`：桌面侧栏、移动端导航、当前账号与退出。
- `src/components/Brand.tsx`：复用品牌组件。
- `src/hooks/useAuth.ts`：useState 保存状态，useEffect 恢复会话并处理卸载，useRef 阻止重复提交，useCallback 提供登录函数。
- `src/hooks/useChatSessions.ts`：会话列表、选中会话、会话级加载状态、请求取消和异步结果的按会话回写。同一会话还会拒绝重复提交，避免并发回答串联。Hook 由 `App` 持有，因此在概览与聊天页之间切换不会丢失当前页面会话。
- `src/pages/ChatPage.tsx`：聊天页面；`ConversationList` 与 `MessageBubble` 分别负责会话列表与单条消息渲染。
- `src/api/chat.ts`：通过 `fetch + ReadableStream` 调用 `/api/chat/stream`，解析 SSE 的 `start`、`delta`、`done`、`error` 事件；该接口是 POST，因此不使用只支持 GET 的原生 `EventSource`。
- `src/pages/KnowledgePage.tsx`：已登录用户的 RAG 知识问答、引用列表和原文查看。
- `src/pages/KnowledgeAdminPage.tsx`：仅人工客服可见的文档导入、向量入库和 Top-K 检索验证页面。
- `src/pages/FaqAdminPage.tsx`：仅人工客服可见的 FAQ 新建、编辑、删除、关键词搜索与服务端分页页面；保存后同步重新向量化。
- `src/api/knowledge.ts`：知识问答和管理 API 的 Cookie、CSRF、上传和错误处理。
- `src/hooks/useWorkspaceRoute.ts`：基于浏览器 History API 的轻量路由，支持 `/chat`、`/knowledge`、`/knowledge/admin`、`/knowledge/faqs` 的前进、后退和直接访问。
- `src/api/auth.ts`：类型定义、请求超时、Cookie/CSRF 与错误映射。
- `src/styles.css`：响应式视觉样式。

认证使用后端 HttpOnly Cookie；CSRF 只保存在内存。页面刷新通过 `/api/auth/me` 恢复身份。角色显示不构成授权，业务权限仍由后端控制。退出失败时保留登录视图并显示错误，避免假装已退出。

## 手动验收

1. 未登录打开 5173，应看到登录页；恢复状态期间显示加载提示。
2. 输入错误密码，应显示错误、保留用户名并清空密码。
3. 使用已有账号登录，应显示账号及后端返回的普通用户/人工客服角色。
4. 刷新页面，应恢复登录状态；点击退出，应回到登录页，刷新后仍未登录。
5. 在 375px 宽屏幕检查表单和导航；用 Tab/Enter 完成登录。
6. 后端未启动、未启用 mysql-tools、请求超时时，应出现明确错误。
7. 点击“开始咨询”，应进入 React 聊天页；新建两个会话分别发送问题，切换后只显示各自消息。
8. 执行 `npm run build`，TypeScript 类型检查和 Vite 构建都应通过。
9. 在“客服会话”新建两个会话，分别发送不同问题；切换后应只显示各自消息。第一个会话的回答尚未完成时切到第二个会话，回答只应回写到第一个会话。
10. 回答生成时应逐段显示文本；点击“停止生成”后保留已显示文本并标注“已停止”，再次发送可正常开始新请求。
11. 启用本地 pgvector 与 Embedding 配置后，打开“知识问答”，提问已入库 FAQ，应看到答案及可点击的引用原文。
12. 使用人工客服账号登录，应出现“知识库管理”；普通用户不显示该入口，直接请求导入或入库接口会被后端拒绝。
13. 使用人工客服账号访问“FAQ 管理”，新建一条 FAQ 后应出现在表格中；编辑答案后在“知识问答”中检索应返回新内容；删除最后一条同来源 FAQ 后，该来源向量应被同步删除。
14. 连续新建 9 条以上 FAQ，使用搜索框和“上一页/下一页”验证服务端分页；普通用户直接打开 `/knowledge/faqs` 会回到普通工作台，且后端接口返回 403。

## 本次验证状态

已执行 `npm run build`：TypeScript 类型检查和 Vite 生产构建通过；`git diff --check` 通过。FAQ 服务层测试覆盖创建、分页查询、编辑后替换向量、删除后移除来源向量。后端 `StreamingTests` 也验证了分块事件、错误事件、超时和客户端取消时释放 Redis 锁。

浏览器端仍需按上述手动验收项连接本机后端，观察真实模型输出的逐段显示和停止效果。

当前环境无法解析 npm registry，`antd` 和 `react-router-dom` 未能安装；因此这一版使用原生语义化表格/表单与 History API 完成功能验收。网络恢复后可替换为 Ant Design 组件和 React Router，但不影响本次 FAQ CRUD、分页和路由的后端权限边界。
