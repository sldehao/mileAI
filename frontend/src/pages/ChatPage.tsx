import { useEffect, useRef, useState, type FormEvent } from 'react';
import { ConversationList } from '../components/ConversationList';
import { MessageBubble } from '../components/MessageBubble';
import type { ChatSessionsController } from '../hooks/useChatSessions';

/** 聊天页协调列表、选中会话和异步发送；具体状态逻辑放在 useChatSessions。 */
export function ChatPage({ chat }: { chat: ChatSessionsController }) {
  const [input, setInput] = useState(''); const endRef = useRef<HTMLDivElement>(null);
  useEffect(() => { endRef.current?.scrollIntoView({ block: 'end', behavior: 'smooth' }); }, [chat.selected?.messages.length, chat.selected?.loading]);
  if (!chat.selected) return null;
  function submit(event: FormEvent<HTMLFormElement>) { event.preventDefault(); if (!input.trim() || chat.selected?.loading) return; void chat.send(input); setInput(''); }
  return <div className="chat-page"><ConversationList sessions={chat.sessions} selectedId={chat.selectedId} onNew={chat.newConversation} onSelect={chat.selectConversation} onDelete={chat.deleteConversation} />
    <section className="chat-panel" aria-label="聊天内容"><header className="chat-header"><div><span className="eyebrow">AI 客服</span><h1>{chat.selected.title}</h1></div><span className={`chat-status ${chat.selected.loading ? 'busy' : ''}`}>{chat.selected.loading ? '正在回答' : '可以开始咨询'}</span></header>
      <div className="message-list" aria-live="polite">{chat.selected.messages.length === 0 ? <div className="empty-chat"><span>✦</span><h2>有什么可以帮你？</h2><p>每个新会话都有独立上下文。你可以咨询产品、订单或售后问题。</p></div> : chat.selected.messages.map(message => <MessageBubble key={message.id} message={message} />)}<div ref={endRef} /></div>
      <form className="composer" onSubmit={submit}><label className="sr-only" htmlFor="chat-question">你的问题</label><textarea id="chat-question" value={input} maxLength={8000} disabled={chat.selected.loading} onChange={event => setInput(event.target.value)} placeholder="输入你的问题，例如：介绍一下退货流程" rows={2} />
        <div className="composer-actions"><span>{input.length}/8000</span>{chat.selected.loading
          ? <button type="button" className="secondary stop-button" onClick={() => chat.cancel(chat.selectedId)}>停止生成</button>
          : <button className="primary" disabled={!input.trim()}>发送 <span aria-hidden="true">↑</span></button>}</div></form>
    </section></div>;
}
