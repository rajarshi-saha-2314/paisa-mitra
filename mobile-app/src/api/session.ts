import * as SecureStore from 'expo-secure-store';
import type { TokenResponse, UserSummary } from './types';

/**
 * Access token: memory only. Refresh token: Android Keystore via SecureStore, but ONLY when the phone itself has a
 * screen lock or biometrics (decided at login). On an unsecured phone nothing survives an app restart, so whoever
 * picks the phone up next must know the MPIN.
 */
const REFRESH_KEY = 'pm.refresh';
const USER_KEY = 'pm.user';

let accessToken: string | null = null;
let refreshToken: string | null = null;
let persist = false;

type Listener = (user: UserSummary | null) => void;
const listeners = new Set<Listener>();

export const session = {
  access: () => accessToken,
  refresh: () => refreshToken,

  onChange(listener: Listener): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  },

  /** Loads a persisted session (does not unlock it; the caller gates on device auth first). */
  async load(): Promise<{ refreshToken: string; user: UserSummary } | null> {
    try {
      const [token, user] = await Promise.all([SecureStore.getItemAsync(REFRESH_KEY), SecureStore.getItemAsync(USER_KEY)]);
      if (!token || !user) {
        return null;
      }
      refreshToken = token;
      persist = true;
      return { refreshToken: token, user: JSON.parse(user) as UserSummary };
    } catch {
      return null;
    }
  },

  async store(tokens: TokenResponse, persistOnDevice?: boolean): Promise<void> {
    if (persistOnDevice !== undefined) {
      persist = persistOnDevice;
    }
    accessToken = tokens.accessToken;
    refreshToken = tokens.refreshToken;
    if (persist) {
      await SecureStore.setItemAsync(REFRESH_KEY, tokens.refreshToken);
      await SecureStore.setItemAsync(USER_KEY, JSON.stringify(tokens.user));
    }
    listeners.forEach((l) => l(tokens.user));
  },

  /** Locks the UI without forgetting the stored session (app went to the background). */
  lock(): void {
    accessToken = null;
  },

  async clear(): Promise<void> {
    accessToken = null;
    refreshToken = null;
    persist = false;
    await Promise.all([
      SecureStore.deleteItemAsync(REFRESH_KEY).catch(() => undefined),
      SecureStore.deleteItemAsync(USER_KEY).catch(() => undefined),
    ]);
    listeners.forEach((l) => l(null));
  },
};
