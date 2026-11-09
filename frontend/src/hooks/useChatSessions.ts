import { useCallback, useEffect, useRef, useState } from 'react';
import { sendChat } from '../api/chat';

export type ChatRole = 'user' | 'assistant';
export interface ChatMessage { id: string; role: ChatRole; text: string; createdAt: number; pending?: boolean; failed?: boolean }
export interface ChatSession { id: string; conversationId: string | null; title: string; messages: ChatMessage[]; loading: boolean }
export interface ChatSessionsController {
  sessions: ChatSession[]; selected: ChatSession | undefined; selectedId: string;
  newConversation: () => void; selectConversation: (id: string) => void; deleteConversation: (id: string) => void;
  send: (text: string) => Promise<void>;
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
  const deleteConversation = useCallback((id: string) => {
    controllers.current.get(id)?.abort();
    setSessions(previous => {
      const remaining = previous.filter(session => session.id !== id);
      const next = remaining.length ? remaining : [newSession()];
      setSelectedId(current => current === id ? next[0].id : current);
      return next;
    });
  }, []);
  const send = useCallback(async (text: string) => {
    const question = text.trim(); const active = sessions.find(session => session.id === selectedId);
    if (!active || !question || active.loading) return;
    const sessionId = active.id; const controller = new AbortController(); controllers.current.set(sessionId, controller);
    const userMessage: ChatMessage = { id: crypto.randomUUID(), role: 'user', text: question, createdAt: Date.now() };
    const waitingMessage: ChatMessage = { id: crypto.randomUUID(), role: 'assistant', text: '', createdAt: Date.now(), pending: true };
    setSessions(previous => previous.map(session => session.id === sessionId ? {
      ...session, loading: true, title: session.messages.length === 0 ? question.slice(0, 18) : session.title,
      messages: [...session.messages, userMessage, waitingMessage],
    } : session));
    try {
      const result = await sendChat(active.conversationId, question, controller.signal);
      setSessions(previous => previous.map(session => session.id === sessionId ? {
        ...session, conversationId: result.conversationId, loading: false,
        messages: session.messages.map(message => message.id === waitingMessage.id ? { ...message, text: result.reply, pending: false } : message),
      } : session));
    } catch (error) {
      if (controller.signal.aborted) return;
      const failure = error instanceof Error ? error.message : '暂时无法获得回答，请稍后重试';
      setSessions(previous => previous.map(session => session.id === sessionId ? {
        ...session, loading: false,
        messages: session.messages.map(message => message.id === waitingMessage.id ? { ...message, text: failure, pending: false, failed: true } : message),
      } : session));
    } finally { controllers.current.delete(sessionId); }
  }, [selectedId, sessions]);
  return { sessions, selected, selectedId, newConversation, selectConversation, deleteConversation, send };
}
