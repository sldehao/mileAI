import type { ChatSession } from '../hooks/useChatSessions';
interface Props { sessions: ChatSession[]; selectedId: string; onSelect: (id: string) => void; onNew: () => void; onDelete: (id: string) => void }
/** 选中会话由父组件统一维护，列表本身没有重复状态。 */
export function ConversationList({ sessions, selectedId, onSelect, onNew, onDelete }: Props) {
  return <aside className="conversation-list" aria-label="聊天会话"><button className="new-conversation" onClick={onNew}>＋ 新建会话</button>
    <div className="conversation-items">{sessions.map(session => <div key={session.id} className={`conversation-row ${session.id === selectedId ? 'selected' : ''}`}>
      <button className="conversation-select" aria-current={session.id === selectedId ? 'page' : undefined} onClick={() => onSelect(session.id)}><span className="conversation-title">{session.title}</span>{session.loading && <span className="conversation-loading">生成中</span>}</button>
      <button className="conversation-delete" aria-label={`删除会话 ${session.title}`} onClick={() => onDelete(session.id)}>×</button>
    </div>)}</div><p className="conversation-tip">会话仅保存在当前页面；新建会话会使用新的上下文。</p>
  </aside>;
}
