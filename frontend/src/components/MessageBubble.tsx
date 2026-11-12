import type { ChatMessage } from '../hooks/useChatSessions';

/** 单条消息只接收显示数据，不保存跨会话状态。 */
export function MessageBubble({ message }: { message: ChatMessage }) {
  if (message.pending) return <article className="message assistant-message pending-message" aria-label="AI 正在回答"><span className="message-author">AI 客服</span><span className="typing-dots"><i /><i /><i /></span></article>;
  return <article className={`message ${message.role === 'user' ? 'user-message' : 'assistant-message'}${message.failed ? ' failed-message' : ''}`}>
    <span className="message-author">{message.role === 'user' ? '你' : message.failed ? 'AI 客服 · 请求失败' : message.cancelled ? 'AI 客服 · 已停止' : 'AI 客服'}</span><p>{message.text}</p>
  </article>;
}
