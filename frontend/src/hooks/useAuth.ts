import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, authApi, type Session } from '../api/auth';
/** 自定义 Hook 集中管理认证；密码及 CSRF 不写入 localStorage。 */
export function useAuth() {
  const [session, setSession] = useState<Session | null>(null);
  const [checking, setChecking] = useState(true);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState('');
  const busy = useRef(false);
  useEffect(() => {
    let active = true;
    authApi.me().then(value => { if (active) setSession(value); }).catch(e => {
      if (active && !(e instanceof ApiError && e.status === 401)) setError(e.message);
    }).finally(() => { if (active) setChecking(false); });
    return () => { active = false; };
  }, []);
  const login = useCallback(async (username: string, password: string) => {
    if (busy.current) return;
    busy.current = true; setPending(true); setError('');
    try { setSession(await authApi.login(username, password)); }
    catch (e) { setError(e instanceof Error ? e.message : '登录失败'); }
    finally { busy.current = false; setPending(false); }
  }, []);
  const logout = async () => {
    if (!session || busy.current) return;
    busy.current = true; setPending(true); setError('');
    try { await authApi.logout(session.csrfToken); setSession(null); }
    catch (e) {
      if (e instanceof ApiError && e.status === 401) setSession(null);
      else setError(e instanceof Error ? e.message : '退出失败');
    } finally { busy.current = false; setPending(false); }
  };
  return { session, checking, pending, error, login, logout };
}
