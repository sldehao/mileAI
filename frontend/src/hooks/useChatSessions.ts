import { useCallback, useEffect, useRef, useState } from 'react';
import { streamChat } from '../api/chat';

export type ChatRole = 'user' | 'assistant';
export interface ChatMessage { id: string; role: ChatRole; text: string; createdAt: number; pending?: boolean; failed?: boolean; cancelled?: boolean }
export interface ChatSession { id: string; conversationId: string | null; title: string; messages: ChatMessage[]; loading: boolean }
export interface ChatSessionsController {
  sessions: ChatSession[]; selected: ChatSession | undefined; selectedId: string;
  newConversation: () => void; selectConversation: (id: string) => void; deleteConversation: (id: string) => void;
  send: (text: string) => Promise<void>; cancel: (id: string) => void;
}
function newSession(): ChatSession { return { id: crypto.randomUUID(), conversationId: null, title: '新对话', messages: [], loading: false }; }

/**
 * 每次请求都会捕获当前 sessionId。用户即使切换到另一会话，异步结果也只会写回原会话，避免消息串联。
 */
export function useChatSessions(): ChatSessionsController {
  const first = useRef(newSession());
  const [sessions, setSessions] = useState<ChatSession[]>(() => [first.current]);
  const [selectedId, setSelectedId] = useState(first.current.id);
  const controllers = useRef(new Map<string, AbortController>());
  useEffect(() => () => controllers.current.forEach(controller => controller.abort()), []);
  const selected = sessions.find(session => session.id === selectedId) ?? sessions[0];
  const newConversation = useCallback(() => { const session = newSession(); setSessions(previous => [session, ...previous]); setSelectedId(session.id); }, []);
  const selectConversation = useCallback((id: string) => setSelectedId(id), []);
  const cancel = useCallback((id: string) => controllers.current.get(id)?.abort(), []);
  const deleteConversation = useCallback((id: string) => {
    cancel(id);
    setSessions(previous => {
      const remaining = previous.filter(session => session.id !== id);
      const next = remaining.length ? remaining : [newSession()];
      setSelectedId(current => current === id ? next[0].id : current);
      return next;
    });
  }, [cancel]);
  const send = useCallback(async (text: string) => {
    const question = text.trim(); const active = sessions.find(session => session.id === selectedId);
    if (!active || !question || active.loading || controllers.current.has(active.id)) return;
    const sessionId = active.id;
    // loading 状态更新发生在下一次渲染。同一事件循环内再次提交时，Map 是额外的并发保护。
    const controller = new AbortController();
    controllers.current.set(sessionId, controller);
    const userMessage: ChatMessage = { id: crypto.randomUUID(), role: 'user', text: question, createdAt: Date.now() };
    const waitingMessage: ChatMessage = { id: crypto.randomUUID(), role: 'assistant', text: '', createdAt: Date.now(), pending: true };
    setSessions(previous => previous.map(session => session.id === sessionId ? {
      ...session, loading: true, title: session.messages.length === 0 ? question.slice(0, 18) : session.title,
      messages: [...session.messages, userMessage, waitingMessage],
    } : session));
    try {
      await streamChat(active.conversationId, question, controller.signal, event => {
        if (event.type === 'error') throw new Error(event.text || '流式请求失败，请稍后重试');
        setSessions(previous => previous.map(session => session.id === sessionId ? {
          ...session,
          conversationId: event.conversationId || session.conversationId,
          loading: event.type === 'done' ? false : session.loading,
          messages: session.messages.map(message => message.id === waitingMessage.id
            ? { ...message, text: event.type === 'delta' ? message.text + event.text : message.text, pending: event.type === 'start' ? message.pending : false }
            : message),
        } : session));
      });
    } catch (error) {
      const cancelled = controller.signal.aborted;
      const failure = cancelled ? '已停止生成' : error instanceof Error ? error.message : '暂时无法获得回答，请稍后重试';
      setSessions(previous => previous.map(session => session.id === sessionId ? {
        ...session, loading: false,
        messages: session.messages.map(message => message.id === waitingMessage.id ? {
          ...message, text: message.text ? `${message.text}\n\n（${failure}）` : failure,
          pending: false, failed: !cancelled, cancelled,
        } : message),
      } : session));
    } finally {
      // 只有自己仍是该会话的在途请求时才删除，不能清掉随后发起请求的控制器。
      if (controllers.current.get(sessionId) === controller) controllers.current.delete(sessionId);
    }
  }, [selectedId, sessions]);
  return { sessions, selected, selectedId, newConversation, selectConversation, deleteConversation, send, cancel };
}
