/** 普通聊天接口只接受会话编号和问题；会话编号不是用户身份凭据。 */
export interface ChatResult { conversationId: string; reply: string; model: string }
export type ChatStreamEvent = {
  type: 'start' | 'delta' | 'done' | 'error'; conversationId: string; text: string; code: string | null;
};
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

/**
 * 此接口使用 POST 携带问题，因此不能直接用只支持 GET 的 EventSource。
 * fetch 的 ReadableStream 逐段解析 SSE 帧，并将 delta 立即交给页面渲染。
 */
export async function streamChat(
  conversationId: string | null, message: string, signal: AbortSignal,
  onEvent: (event: ChatStreamEvent) => void,
): Promise<void> {
  const response = await fetch('/api/chat/stream', {
    method: 'POST', credentials: 'same-origin', signal,
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify({ conversationId, message }),
  });
  if (!response.ok) {
    const body = await response.json().catch(() => ({} as ApiFailure));
    throw new Error((body as ApiFailure).message || '流式聊天请求失败，请稍后重试');
  }
  if (!response.body) throw new Error('浏览器不支持流式响应');

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let ended = false;
  const consume = () => {
    // 事件之间由一个空行分隔；保留未接收完整的半帧到下一次读取。
    const frames = buffer.split(/\r?\n\r?\n/);
    buffer = frames.pop() ?? '';
    for (const frame of frames) {
      const fields = frame.split(/\r?\n/);
      const type = fields.find(line => line.startsWith('event:'))?.slice(6).trim();
      const data = fields.filter(line => line.startsWith('data:')).map(line => line.slice(5).trim()).join('\n');
      if (!type || !data || !['start', 'delta', 'done', 'error'].includes(type)) continue;
      if (ended) continue;
      let value: Omit<ChatStreamEvent, 'type'>;
      try {
        value = JSON.parse(data) as Omit<ChatStreamEvent, 'type'>;
      } catch {
        throw new Error('流式聊天返回格式异常');
      }
      // onEvent 抛出的服务端 error 需要原样交给调用方，而不是误报为 JSON 解析失败。
      if (type === 'done' || type === 'error') ended = true;
      onEvent({ type: type as ChatStreamEvent['type'], conversationId: value.conversationId, text: value.text ?? '', code: value.code ?? null });
    }
  };
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      consume();
    }
    buffer += decoder.decode();
    consume();
    if (!ended) throw new Error('回答连接中断，请重试');
  } catch (error) {
    await reader.cancel(error).catch(() => undefined);
    throw error;
  } finally {
    reader.releaseLock();
  }
}
