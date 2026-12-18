import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';

import * as api from './api';

type Status = 'loading' | 'in' | 'out';

type AuthContextValue = {
  status: Status;
  login: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
};

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading');

  useEffect(() => {
    api.setSessionExpiredHandler(() => setStatus('out'));
    // Ao abrir a página, tenta recuperar a sessão pelo cookie do refresh token.
    api.refresh().then((ok) => setStatus(ok ? 'in' : 'out'));
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    await api.login(email, password);
    setStatus('in');
  }, []);

  const logout = useCallback(async () => {
    await api.logout();
    setStatus('out');
  }, []);

  const value = useMemo(() => ({ status, login, logout }), [status, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth precisa estar dentro de <AuthProvider>');
  return ctx;
}
