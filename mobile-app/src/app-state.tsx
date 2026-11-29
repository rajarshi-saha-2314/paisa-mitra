import NetInfo from '@react-native-community/netinfo';
import * as LocalAuthentication from 'expo-local-authentication';
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { AppState } from 'react-native';
import { refreshSession } from './api/client';
import { api } from './api/endpoints';
import { ApiProblem } from './api/problem';
import { session } from './api/session';
import type { Language, UserSummary } from './api/types';
import { RELOCK_AFTER_MS } from './config';
import { translate, type StringKey } from './i18n/strings';
import { newId } from './lib/id';
import { createCache } from './offline/cache';
import { createQueue, RejectedError, type QueuedRequest } from './offline/queue';
import { deviceStore } from './offline/storage';

export const cache = createCache(deviceStore);
export const queue = createQueue(deviceStore, newId);

const LANG_KEY = 'pm.ui.language';

/** Sends one queued item. 4xx = the server said no (RejectedError); anything else stays queued. */
async function sendQueued(item: QueuedRequest): Promise<void> {
  try {
    if (item.kind === 'SET_LANGUAGE') {
      await api.setPreferences(item.payload.language as Language, item.id);
    }
  } catch (e) {
    if (e instanceof ApiProblem && !e.transient && e.status !== 401) {
      throw new RejectedError(e.code);
    }
    throw e;
  }
}

type Phase = 'starting' | 'locked' | 'signedOut' | 'ready';

interface AppStateValue {
  phase: Phase;
  user: UserSummary | null;
  online: boolean;
  language: Language;
  t: (key: StringKey | string) => string;
  pending: QueuedRequest[];
  lastSyncedLanguage: Language | null;
  login: (phone: string, mpin: string) => Promise<void>;
  unlock: () => Promise<boolean>;
  logout: () => Promise<void>;
  changeLanguage: (lang: Language) => Promise<void>;
  flush: () => Promise<void>;
}

const Ctx = createContext<AppStateValue | null>(null);

/** Phone must have a screen lock or biometrics for us to keep a session across app restarts. */
async function deviceIsSecured(): Promise<boolean> {
  try {
    const level = await LocalAuthentication.getEnrolledLevelAsync();
    return level !== LocalAuthentication.SecurityLevel.NONE;
  } catch {
    return false;
  }
}

export function AppStateProvider({ children }: { children: ReactNode }) {
  const [phase, setPhase] = useState<Phase>('starting');
  const [user, setUser] = useState<UserSummary | null>(null);
  const [online, setOnline] = useState(true);
  const [language, setLanguage] = useState<Language>('HI');
  const [pending, setPending] = useState<QueuedRequest[]>([]);
  const [lastSyncedLanguage, setLastSynced] = useState<Language | null>(null);
  const backgroundedAt = useRef<number | null>(null);

  const t = useCallback((key: string) => translate(language, key), [language]);

  const flush = useCallback(async () => {
    if (!session.access()) {
      return;
    }
    const before = await queue.list();
    await queue.flush(sendQueued);
    const after = await queue.list();
    const sent = before.filter((b) => b.status === 'PENDING' && !after.some((a) => a.id === b.id));
    const lang = sent.reverse().find((s) => s.kind === 'SET_LANGUAGE');
    if (lang) {
      setLastSynced(lang.payload.language as Language);   // shown as "saved" only now, after the server's 2xx
    }
  }, []);

  // Boot: UI language, queue state, persisted session (gated by device unlock).
  useEffect(() => {
    void (async () => {
      const saved = await deviceStore.getItem(LANG_KEY).catch(() => null);
      if (saved === 'EN' || saved === 'HI') {
        setLanguage(saved);
      }
      setPending(await queue.list());
      const stored = await session.load();
      if (stored) {
        setUser(stored.user);
        setPhase('locked');
      } else {
        setPhase('signedOut');
      }
    })();
    const unsubQueue = queue.subscribe(setPending);
    const unsubSession = session.onChange((u) => {
      setUser(u);
      if (!u) {
        setPhase('signedOut');
      }
    });
    return () => {
      unsubQueue();
      unsubSession();
    };
  }, []);

  // Connectivity: flush the outbox whenever we come back online.
  useEffect(() => NetInfo.addEventListener((state) => {
    const isOnline = state.isConnected !== false && state.isInternetReachable !== false;
    setOnline(isOnline);
    if (isOnline) {
      void flush();
    }
  }), [flush]);

  // Re-lock after a while in the background (shared phones).
  useEffect(() => {
    const sub = AppState.addEventListener('change', (next) => {
      if (next === 'background') {
        backgroundedAt.current = Date.now();
      } else if (next === 'active' && backgroundedAt.current !== null) {
        const away = Date.now() - backgroundedAt.current;
        backgroundedAt.current = null;
        if (away > RELOCK_AFTER_MS && session.refresh()) {
          session.lock();
          setPhase((p) => (p === 'ready' ? 'locked' : p));
        } else {
          void flush();
        }
      }
    });
    return () => sub.remove();
  }, [flush]);

  const afterSignIn = useCallback(async () => {
    setPhase('ready');
    await flush();
    // Adopt the server's language unless the customer has an unsent change of their own.
    if (!(await queue.list()).some((i) => i.kind === 'SET_LANGUAGE' && i.status === 'PENDING')) {
      try {
        const prefs = await api.preferences();
        setLanguage(prefs.preferredLanguage);
        setLastSynced(prefs.preferredLanguage);
        await deviceStore.setItem(LANG_KEY, prefs.preferredLanguage);
      } catch {
        // keep the local choice
      }
    }
  }, [flush]);

  const login = useCallback(async (phone: string, mpin: string) => {
    const tokens = await api.login(phone, mpin);
    if (tokens.user.role !== 'CUSTOMER') {
      throw new ApiProblem(401, 'INVALID_CREDENTIALS', '');
    }
    await session.store(tokens, await deviceIsSecured());
    await afterSignIn();
  }, [afterSignIn]);

  const unlock = useCallback(async () => {
    const result = await LocalAuthentication.authenticateAsync({ promptMessage: translate(language, 'unlockTitle') });
    if (!result.success) {
      return false;
    }
    try {
      await refreshSession();
    } catch (e) {
      if (e instanceof ApiProblem && e.transient) {
        setPhase('ready');   // offline: unlocked, the screens show cached data with the offline banner
        return true;
      }
      return false;          // refresh rejected: session cleared -> signedOut
    }
    await afterSignIn();
    return true;
  }, [language, afterSignIn]);

  const logout = useCallback(async () => {
    const token = session.refresh();
    await session.clear();
    await cache.clear();     // a shared phone must not show the previous customer's data
    await queue.clear();
    setLastSynced(null);
    if (token) {
      await api.logout(token).catch(() => undefined);   // best effort: revokes the token family server-side
    }
  }, []);

  const changeLanguage = useCallback(async (lang: Language) => {
    setLanguage(lang);
    await deviceStore.setItem(LANG_KEY, lang);
    if (session.refresh()) {
      await queue.enqueue('SET_LANGUAGE', { language: lang });
      void flush();
    }
  }, [flush]);

  const value = useMemo<AppStateValue>(() => ({
    phase, user, online, language, t, pending, lastSyncedLanguage, login, unlock, logout, changeLanguage, flush,
  }), [phase, user, online, language, t, pending, lastSyncedLanguage, login, unlock, logout, changeLanguage, flush]);

  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useApp(): AppStateValue {
  const v = useContext(Ctx);
  if (!v) {
    throw new Error('useApp must be used inside AppStateProvider');
  }
  return v;
}

/** User-facing message for any error. */
export function useErrorText() {
  const { t } = useApp();
  return (e: unknown) => {
    if (e instanceof ApiProblem) {
      if (e.status === 0) {
        return t('networkError');
      }
      const msg = t(e.code);
      return msg !== e.code ? msg : (e.detail || t('genericError'));
    }
    return t('genericError');
  };
}
