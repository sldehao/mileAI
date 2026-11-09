import { defineConfig, loadEnv } from 'vite';
// 同源代理使浏览器继续使用后端 Cookie，避免在前端保存访问令牌。
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '');
  const target = env.BACKEND_URL || 'http://127.0.0.1:8080';
  return { server: { port: 5173, strictPort: true, proxy: {
    '/api': { target }, '/ws': { target, ws: true }, '/chat.html': { target }
  } } };
});
