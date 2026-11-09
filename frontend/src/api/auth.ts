/** 登录身份由后端会话决定，不能由浏览器自行指定角色。 */
export interface Session { authenticated: boolean; username: string; role: 'CUSTOMER' | 'SUPPORT'; csrfToken: string }
export class ApiError extends Error { constructor(public status: number, message: string) { super(message); } }
async function request<T>(path: string, body?: unknown, csrf?: string): Promise<T> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 15000);
  try {
    const headers: Record<string, string> = { 'X-Requested-With': 'XMLHttpRequest' };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (csrf) headers['X-CSRF-Token'] = csrf;
    const response = await fetch(`/api/auth/${path}`, { method: body === undefined ? 'GET' : 'POST', headers,
      credentials: 'same-origin', signal: controller.signal, body: body === undefined ? undefined : JSON.stringify(body) });
    const data = await response.json().catch(() => null);
    if (!response.ok) {
      const messages: Record<number, string> = { 401: '账号、密码或登录状态无效', 403: '会话验证失败，请刷新后重试',
        404: '账号服务未启用，请确认后端启用了 mysql-tools 配置', 429: '操作过于频繁，请稍后重试' };
      throw new ApiError(response.status, messages[response.status] || '账号服务暂不可用，请稍后重试');
    }
    return data as T;
  } catch (error) {
    if (error instanceof ApiError) throw error;
    throw new Error(controller.signal.aborted ? '请求超时，请重试' : '无法连接账号服务，请检查后端是否启动');
  } finally { clearTimeout(timer); }
}
function validateSession(data: Session): Session {
  if (!data?.authenticated || !data.username || !data.csrfToken || !['CUSTOMER', 'SUPPORT'].includes(data.role))
    throw new Error('账号服务返回格式异常');
  return data;
}
export const authApi = {
  me: () => request<Session>('me').then(validateSession),
  login: (username: string, password: string) => request<Session>('login', { username, password }).then(validateSession),
  logout: (csrf: string) => request('logout', {}, csrf),
};
