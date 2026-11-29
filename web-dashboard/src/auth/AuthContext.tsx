import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { clearSession, onSessionChange, refreshSession, storeSession } from '../api/client';
import { auth } from '../api/endpoints';
import { tokenStore } from '../api/tokenStore';
import type { UserSummary } from '../api/types';

interface AuthState {
  user: UserSummary | null;
  /** True until we know whether a stored refresh token still works. */
  restoring: boolean;
  login: (loginId: string, password: string) => Promise<UserSummary>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthState | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserSummary | null>(null);
  const [restoring, setRestoring] = useState(() => tokenStore.refresh() !== null);

  useEffect(() => onSessionChange((tokens) => setUser(tokens?.user ?? null)), []);

  useEffect(() => {
    if (!tokenStore.refresh()) {
      return;
    }
    refreshSession()
      .catch(() => undefined)   // expired/revoked: stay logged out
      .finally(() => setRestoring(false));
  }, []);

  const login = useCallback(async (loginId: string, password: string) => {
    const tokens = await auth.login(loginId, password);
    storeSession(tokens);
    return tokens.user;
  }, []);

  const logout = useCallback(async () => {
    const refreshToken = tokenStore.refresh();
    clearSession();
    if (refreshToken) {
      await auth.logout(refreshToken).catch(() => undefined);   // best effort: revokes the token family server-side
    }
  }, []);

  const value = useMemo(() => ({ user, restoring, login, logout }), [user, restoring, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
