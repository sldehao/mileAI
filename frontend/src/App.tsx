import { useAuth } from './hooks/useAuth';
import { LoginPage } from './pages/LoginPage';
import { DashboardPage } from './pages/DashboardPage';
import { AppLayout } from './components/AppLayout';
import { ChatPage } from './pages/ChatPage';
import { useChatSessions } from './hooks/useChatSessions';
import { KnowledgePage } from './pages/KnowledgePage';
import { KnowledgeAdminPage } from './pages/KnowledgeAdminPage';
import { FaqAdminPage } from './pages/FaqAdminPage';
import { useWorkspaceRoute } from './hooks/useWorkspaceRoute';
import { HumanChatPage } from './pages/HumanChatPage';
export default function App() {
  const auth = useAuth();
  const { page, navigate } = useWorkspaceRoute();
  const chat = useChatSessions();
  if (auth.checking) return <main className="loading" role="status">正在恢复登录状态…</main>;
  if (!auth.session) return <LoginPage pending={auth.pending} error={auth.error} onLogin={auth.login}/>;
  const safePage = auth.session.role === 'SUPPORT' || !['knowledge-admin', 'faq-admin'].includes(page) ? page : 'dashboard';
  return <AppLayout session={auth.session} pending={auth.pending} error={auth.error} onLogout={auth.logout} page={safePage} onNavigate={navigate}>
    {safePage === 'chat' ? <ChatPage chat={chat} /> : safePage === 'human-chat' ? <HumanChatPage session={auth.session} /> : safePage === 'knowledge' ? <KnowledgePage session={auth.session} /> : safePage === 'knowledge-admin' ? <KnowledgeAdminPage session={auth.session} /> : safePage === 'faq-admin' ? <FaqAdminPage session={auth.session} /> : <DashboardPage session={auth.session} onStartChat={() => navigate('chat')} />}
  </AppLayout>;
}
