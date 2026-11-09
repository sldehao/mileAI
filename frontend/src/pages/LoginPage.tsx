import { useState, type FormEvent } from 'react';
import { Brand } from '../components/Brand';
interface Props { pending: boolean; error: string; onLogin: (username: string, password: string) => Promise<void> }
/** 受控表单负责输入交互，认证请求交给 useAuth。 */
export function LoginPage({ pending, error, onLogin }: Props) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [visible, setVisible] = useState(false);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!username.trim() || !password || pending) return;
    try { await onLogin(username.trim(), password); } finally { setPassword(''); }
  }
  return <main className="login-layout">
    <section className="intro"><Brand/><div className="intro-copy"><span className="eyebrow">每一次提问，都值得被认真回应</span>
      <h1>让服务更贴近你。</h1><p>从一个问题开始，连接知识、订单与售后。<br/>你的专属客服空间，随时为你准备。</p>
      <div className="conversation"><span className="mini-label">服务，从理解开始</span><div className="sample-question">想了解订单的最新进度。</div><div className="sample-answer">登录后，让我们一起看看。<span>订单查询 · 售后进度 · 日常咨询</span></div></div>
      </div><footer>知伴客服工作台 <span>简单 · 清晰 · 有回应</span></footer></section>
    <section className="login-panel"><div className="login-card"><span className="eyebrow">欢迎回来</span><h2>登录你的客服空间</h2><p className="muted">使用已有账号，继续你的服务体验。</p>
      <form onSubmit={submit} aria-busy={pending}>
        <label htmlFor="username">用户名</label><input id="username" autoComplete="username" required maxLength={32} value={username} onChange={e => setUsername(e.target.value)} disabled={pending} placeholder="请输入用户名"/>
        <label htmlFor="password">密码</label><div className="password-field"><input id="password" type={visible ? 'text' : 'password'} autoComplete="current-password" required maxLength={128} value={password} onChange={e => setPassword(e.target.value)} disabled={pending} placeholder="请输入密码"/><button type="button" className="reveal" aria-label={visible ? '隐藏密码' : '显示密码'} aria-pressed={visible} onClick={() => setVisible(!visible)}>{visible ? '隐藏' : '显示'}</button></div>
        {error && <p className="error" role="alert">{error}</p>}
        <button className="primary full" disabled={pending || !username.trim() || !password}>{pending ? '正在登录…' : '登录'} <span aria-hidden="true">→</span></button>
      </form><p className="account-help">还没有账号或忘记密码？<br/><a href="/chat.html">前往现有客服页面注册或找回密码 ↗</a></p>
      <div className="privacy-note">仅查询你有权访问的订单与售后信息。</div>
    </div></section>
  </main>;
}
