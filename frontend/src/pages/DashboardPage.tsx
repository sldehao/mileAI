import type { Session } from '../api/auth';
export function DashboardPage({ session, onStartChat }: { session: Session; onStartChat: () => void }) {
  return <><div className="page-heading"><span className="eyebrow">你的服务空间</span><h1>你好，{session.username}</h1><p className="muted">从这里开始，找到你需要的帮助。</p></div>
    <section className="welcome-card"><div><span className="pill">AI 客服助手</span><h2>让每个问题，都有下一步。</h2><p>咨询常见问题，或提供订单号，查询订单与关联售后进度。</p><button className="primary" onClick={onStartChat}>开始咨询 <span aria-hidden="true">↗</span></button></div><div className="hero-symbol" aria-hidden="true">✳</div></section>
    <h2 className="section-title">你可以这样开始</h2><div className="feature-grid">{[
      ['01', '订单查询', '提供订单号，查询你有权访问的订单状态。'],
      ['02', '售后进度', '从订单关联售后记录，了解当前处理进度。'],
      ['03', '知识问答', '询问常见业务问题，获取客服帮助。'],
    ].map(([number, title, description]) => <article className="feature-card" key={number}><span className="feature-number">{number}</span><h3>{title}</h3><p>{description}</p></article>)}</div>
    <section className="scope-note"><strong>{session.role === 'SUPPORT' ? '人工客服权限' : '你的数据，由你掌握'}</strong><p>{session.role === 'SUPPORT' ? '仅可代查分配给你的客户。请在现有客服页面使用人工客服工作台。' : '只能访问属于自己的订单。聊天中的角色指令不会改变你的账号权限。'}</p></section>
  </>;
}
