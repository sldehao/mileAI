/** 普通聊天接口只接受会话编号和问题；会话编号不是用户身份凭据。 */
export interface ChatResult { conversationId: string; reply: string; model: string }
interface ApiFailure { message?: string }

export async function sendChat(conversationId: string | null, message: string, signal: AbortSignal): Promise<ChatResult> {
  const response = await fetch('/api/chat', {
    method: 'POST', credentials: 'same-origin', signal,
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ conversationId, message }),
  });
  const body = await response.json().catch(() => ({} as ApiFailure));
  if (!response.ok) throw new Error((body as ApiFailure).message || '暂时无法获得回答，请稍后重试');
  const result = body as ChatResult;
  if (!result.conversationId || !result.reply) throw new Error('聊天服务返回格式异常');
  return result;
}
