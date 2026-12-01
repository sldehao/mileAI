import { useEffect, useRef, useState, type FormEvent } from 'react';
import type { Session } from '../api/auth';

type Message = { id: string; conversationId: string; senderId: string; seq: number; content: string; status: string };
type Room = { id: string; customerId: string; supportId: string };
async function post<T>(path: string, body: unknown, csrf: string): Promise<T> {
  const response = await fetch(path, { method: 'POST', credentials: 'same-origin', headers: { 'Content-Type': 'application/json', 'X-CSRF-Token': csrf }, body: JSON.stringify(body) });
  if (!response.ok) { const data = await response.json().catch(() => null); throw new Error(data?.message || `请求失败 (${response.status})`); }
  return response.json() as Promise<T>;
}
/** 人工客服通道按序号重连，消息 ID 去重；访问范围由服务端校验。 */
export function HumanChatPage({ session }: { session: Session }) {
  const [peer, setPeer] = useState(''); const [room, setRoom] = useState<Room | null>(null); const [messages, setMessages] = useState<Message[]>([]);
  const [status, setStatus] = useState('未连接'); const [error, setError] = useState(''); const [text, setText] = useState(''); const [pending, setPending] = useState(false);
  const cursor = useRef(0); const pendingMessage = useRef<{ id: string; content: string } | null>(null);
  useEffect(() => {
    if (!room) return; let stopped = false; let socket: WebSocket | undefined; let timer: ReturnType<typeof setTimeout>;
    const connect = () => {
      if (stopped) return; setStatus('连接中');
      socket = new WebSocket(`${location.protocol === 'https:' ? 'wss:' : 'ws:'}//${location.host}/ws/im?conversationId=${encodeURIComponent(room.id)}&afterSeq=${cursor.current}`);
      socket.onopen = () => setStatus('已连接');
      socket.onmessage = event => { try { const data = JSON.parse(event.data) as { type: string; message: Message }; if (data.type !== 'message' || !data.message?.id) return;
        cursor.current = Math.max(cursor.current, data.message.seq); setMessages(old => old.some(item => item.id === data.message.id) ? old : [...old, data.message].sort((a,b) => a.seq-b.seq));
      } catch { setError('收到无法解析的消息'); } };
      socket.onclose = () => { if (!stopped) { setStatus('连接中断，正在重连'); timer = setTimeout(connect, 2000); } };
      socket.onerror = () => socket?.close();
    }; connect(); return () => { stopped = true; clearTimeout(timer); socket?.close(); };
  }, [room]);
  async function open(event: FormEvent) { event.preventDefault(); setError(''); setPending(true); try {
    const next = await post<Room>('/api/im/conversations', { peerId: peer.trim() }, session.csrfToken);
    cursor.current = 0; setMessages([]); pendingMessage.current = null; setRoom(next);
  } catch (e) { setError(e instanceof Error ? e.message : '会话打开失败'); } finally { setPending(false); } }
  async function send(event: FormEvent) { event.preventDefault(); if (!room || !text.trim() || pending) return;
    const content = text.trim(); const draft = pendingMessage.current?.content === content ? pendingMessage.current : { id: crypto.randomUUID(), content }; pendingMessage.current = draft;
    setPending(true); setError(''); try { await post(`/api/im/conversations/${room.id}/messages`, { clientMessageId: draft.id, content }, session.csrfToken); pendingMessage.current = null; setText(''); }
    catch (e) { setError((e instanceof Error ? e.message : '发送失败') + '；保持内容不变可重试'); } finally { setPending(false); }
  }
  return <section className="chat-panel"><header className="chat-header"><div><h1>人工客服</h1><p>输入已分配的{session.role === 'SUPPORT' ? '客户' : '客服'}用户 ID，打开会话。</p></div><span role="status">{status}</span></header>
    <form onSubmit={open} className="composer-actions"><label>对方用户 ID <input value={peer} onChange={e => setPeer(e.target.value)} required /></label><button className="secondary" disabled={pending}>打开会话</button></form>
    {error && <p role="alert" className="error">{error}</p>}
    <div className="message-list" aria-live="polite">{messages.map(item => <article className="message-bubble" key={item.id}><small>{item.senderId} · #{item.seq}</small><p>{item.content}</p></article>)}</div>
    <form className="composer" onSubmit={send}><label htmlFor="human-message">消息</label><textarea id="human-message" value={text} onChange={e => setText(e.target.value)} maxLength={8000} disabled={!room || pending} /><button className="primary" disabled={!room || pending || !text.trim()}>发送</button></form>
  </section>;
}
