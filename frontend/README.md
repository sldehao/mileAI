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

- `src/App.tsx`：根据认证状态显示加载页、登录页或布局，并在概览与聊天页之间切换。
- `src/pages/LoginPage.tsx`：受控用户名/密码表单、密码显示切换、提交中与失败提示。
- `src/pages/DashboardPage.tsx`：服务概览和现有客服入口，不展示伪造统计。
- `src/components/AppLayout.tsx`：桌面侧栏、移动端导航、当前账号与退出。
- `src/components/Brand.tsx`：复用品牌组件。
- `src/hooks/useAuth.ts`：useState 保存状态，useEffect 恢复会话并处理卸载，useRef 阻止重复提交，useCallback 提供登录函数。
- `src/hooks/useChatSessions.ts`：会话列表、选中会话、会话级加载状态、请求取消和异步结果的按会话回写。Hook 由 `App` 持有，因此在概览与聊天页之间切换不会丢失当前页面会话。
- `src/pages/ChatPage.tsx`：聊天页面；`ConversationList` 与 `MessageBubble` 分别负责会话列表与单条消息渲染。
- `src/api/chat.ts`：调用已有 `/api/chat`，将服务端返回的 `conversationId` 作为后续同一会话的上下文标识。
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
7. 点击“开始咨询”，应进入同源代理的既有聊天页面并复用登录会话。
8. 执行 `npm run build`，TypeScript 类型检查和 Vite 构建都应通过。
9. 在“客服会话”新建两个会话，分别发送不同问题；切换后应只显示各自消息。第一个会话的回答尚未完成时切到第二个会话，回答只应回写到第一个会话。

## 本次验证状态

已使用本机缓存的 TypeScript 5.9.3 对 8 个 TS/TSX 源文件完成语法转译检查，0 错误；`git diff --check` 通过。

当前执行环境访问 npm registry 返回 ENOTFOUND，React 依赖不在本机 npm 缓存中，因此依赖安装、完整类型检查、Vite 构建、浏览器及真实登录联调尚未完成。语法检查不等同于构建或运行验收通过。首次成功安装后应保留生成的 package-lock.json。
