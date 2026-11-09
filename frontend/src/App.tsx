import { useState } from 'react';
import { useAuth } from './hooks/useAuth';
import { LoginPage } from './pages/LoginPage';
import { DashboardPage } from './pages/DashboardPage';
import { AppLayout } from './components/AppLayout';
import { ChatPage } from './pages/ChatPage';
import { useChatSessions } from './hooks/useChatSessions';
export default function App() {
  const auth = useAuth();
  const [page, setPage] = useState<'dashboard' | 'chat'>('dashboard');
  const chat = useChatSessions();
  if (auth.checking) return <main className="loading" role="status">正在恢复登录状态…</main>;
  if (!auth.session) return <LoginPage pending={auth.pending} error={auth.error} onLogin={auth.login}/>;
  return <AppLayout session={auth.session} pending={auth.pending} error={auth.error} onLogout={auth.logout} page={page} onNavigate={setPage}>
    {page === 'chat' ? <ChatPage chat={chat} /> : <DashboardPage session={auth.session} onStartChat={() => setPage('chat')} />}
  </AppLayout>;
}
