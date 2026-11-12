import { useState, type ReactNode } from 'react';
import type { Session } from '../api/auth';
import { Brand } from './Brand';
export type WorkspacePage = 'dashboard' | 'chat' | 'knowledge' | 'knowledge-admin' | 'faq-admin';
interface Props { session: Session; pending: boolean; error: string; onLogout: () => Promise<void>; page: WorkspacePage; onNavigate: (page: WorkspacePage) => void; children: ReactNode }
/** 布局只负责导航与容器；角色展示不是后端授权的替代。 */
export function AppLayout({ session, pending, error, onLogout, page, onNavigate, children }: Props) {
  const [open, setOpen] = useState(false);
  const navigate = (next: WorkspacePage) => { onNavigate(next); setOpen(false); };
  const labels: Record<WorkspacePage, string> = { dashboard: '服务概览', chat: '客服会话', knowledge: '知识问答', 'knowledge-admin': '知识库管理', 'faq-admin': 'FAQ 管理' };
  return <div className="workspace"><aside className={open ? 'sidebar open' : 'sidebar'}><Brand/><span className="nav-caption">工作空间</span><nav aria-label="主导航"><button className={page === 'dashboard' ? 'nav-active' : ''} aria-current={page === 'dashboard' ? 'page' : undefined} onClick={() => navigate('dashboard')}>◈ <span>服务概览</span></button><button className={page === 'chat' ? 'nav-active' : ''} aria-current={page === 'chat' ? 'page' : undefined} onClick={() => navigate('chat')}>◌ <span>客服会话</span></button><button className={page === 'knowledge' ? 'nav-active' : ''} aria-current={page === 'knowledge' ? 'page' : undefined} onClick={() => navigate('knowledge')}>◇ <span>知识问答</span></button>{session.role === 'SUPPORT' && <><button className={page === 'knowledge-admin' ? 'nav-active' : ''} aria-current={page === 'knowledge-admin' ? 'page' : undefined} onClick={() => navigate('knowledge-admin')}>▣ <span>知识库管理</span></button><button className={page === 'faq-admin' ? 'nav-active' : ''} aria-current={page === 'faq-admin' ? 'page' : undefined} onClick={() => navigate('faq-admin')}>☷ <span>FAQ 管理</span></button></>}</nav><div className="sidebar-note">有问题，随时聊聊。<p>AI 助手协助理解问题，业务系统核实真实信息。</p></div></aside>
    <div className="workspace-main"><header className="topbar"><button className="menu-button" onClick={() => setOpen(!open)} aria-expanded={open} aria-label="展开导航">☰</button><span>工作空间 <span className="muted">/ {labels[page]}</span></span><div className="user-actions"><span className="avatar" aria-hidden="true">{session.username.slice(0, 1).toUpperCase()}</span><span>{session.username}<small>{session.role === 'SUPPORT' ? '人工客服' : '普通用户'}</small></span><button className="text-button" disabled={pending} onClick={() => void onLogout()}>{pending ? '退出中…' : '退出登录'}</button></div></header>
    <main id="main-content" className="content">{error && <p role="alert" className="error">{error}</p>}{children}</main></div></div>;
}
