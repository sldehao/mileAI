import { useCallback, useEffect, useState } from 'react';
import type { WorkspacePage } from '../components/AppLayout';

const paths: Record<WorkspacePage, string> = { dashboard: '/', chat: '/chat', 'human-chat': '/human-chat', knowledge: '/knowledge', 'knowledge-admin': '/knowledge/admin', 'faq-admin': '/knowledge/faqs' };
function readPath(): WorkspacePage {
  return (Object.entries(paths).find(([, path]) => path === window.location.pathname)?.[0] as WorkspacePage | undefined) ?? 'dashboard';
}
/** 基于浏览器 History API 的轻量路由；部署时需把未知前端路径回退到 index.html。 */
export function useWorkspaceRoute() {
  const [page, setPage] = useState<WorkspacePage>(readPath);
  useEffect(() => { const handler = () => setPage(readPath()); window.addEventListener('popstate', handler); return () => window.removeEventListener('popstate', handler); }, []);
  const navigate = useCallback((next: WorkspacePage) => { const path = paths[next]; if (window.location.pathname !== path) window.history.pushState(null, '', path); setPage(next); }, []);
  return { page, navigate };
}
