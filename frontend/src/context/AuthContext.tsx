import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import type { TokenPair, User } from '../types';
import { apiFetch, getTokens, setTokens, subscribeAuth } from '../lib/api';

interface AuthContextValue {
  user: User | null;
  initializing: boolean;
  login: (email: string, password: string) => Promise<void>;
  register: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<User | null>(null);
  const [initializing, setInitializing] = useState(true);

  useEffect(() => {
    let cancelled = false;

    const unsubscribe = subscribeAuth(() => {
      if (!getTokens()) setUser(null);
    });

    async function restoreSession() {
      if (getTokens()?.accessToken) {
        try {
          const me = await apiFetch<User>('/api/users/me');
          if (!cancelled) setUser(me);
        } catch {
          if (!cancelled) setUser(null);
        }
      }
      if (!cancelled) setInitializing(false);
    }

    void restoreSession();
    return () => {
      cancelled = true;
      unsubscribe();
    };
  }, []);

  const login = useCallback(async (email: string, password: string) => {
    const pair = await apiFetch<TokenPair>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
      auth: false,
    });
    setTokens(pair);
    try {
      const me = await apiFetch<User>('/api/users/me', { retryOn401: false });
      setUser(me);
    } catch (error) {
      setTokens(null);
      throw error;
    }
  }, []);

  const register = useCallback(
    async (email: string, password: string) => {
      await apiFetch<User>('/api/auth/register', {
        method: 'POST',
        body: { email, password },
        auth: false,
      });
      await login(email, password);
    },
    [login],
  );

  const logout = useCallback(async () => {
    const current = getTokens();
    if (current?.refreshToken) {
      try {
        await apiFetch<void>('/api/auth/logout', {
          method: 'POST',
          body: { refreshToken: current.refreshToken },
          auth: false,
        });
      } catch {
        // Best-effort revocation; local session is cleared regardless.
      }
    }
    setTokens(null);
    setUser(null);
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({ user, initializing, login, register, logout }),
    [user, initializing, login, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside AuthProvider');
  return context;
}
