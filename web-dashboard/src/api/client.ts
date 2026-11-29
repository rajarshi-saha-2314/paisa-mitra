import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios';
import { tokenStore } from './tokenStore';
import type { TokenResponse } from './types';

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080').replace(/\/+$/, '');

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 20_000,
  headers: {
    // ngrok's free tier answers browser requests with an HTML interstitial unless this header is present.
    'ngrok-skip-browser-warning': 'true',
  },
});

api.interceptors.request.use((config) => {
  const token = tokenStore.access();
  if (token && !config.headers.has('Authorization')) {
    config.headers.set('Authorization', `Bearer ${token}`);
  }
  return config;
});

type Listener = (tokens: TokenResponse | null) => void;
const listeners = new Set<Listener>();

/** AuthProvider subscribes so a refresh (or a failed one) updates the UI everywhere. */
export function onSessionChange(listener: Listener): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

function publish(tokens: TokenResponse | null): void {
  listeners.forEach((l) => l(tokens));
}

export function storeSession(tokens: TokenResponse): void {
  tokenStore.setAccess(tokens.accessToken);
  tokenStore.setRefresh(tokens.refreshToken);
  publish(tokens);
}

export function clearSession(): void {
  tokenStore.clear();
  publish(null);
}

let refreshing: Promise<TokenResponse> | null = null;

/**
 * Single-flight refresh: concurrent 401s share ONE refresh call. Two parallel refreshes with the same token would
 * look like token reuse to identity-service, which revokes the whole family (logging the user out).
 */
export function refreshSession(): Promise<TokenResponse> {
  const refreshToken = tokenStore.refresh();
  if (!refreshToken) {
    return Promise.reject(new Error('No refresh token'));
  }
  refreshing ??= axios
    .post<TokenResponse>(`${API_BASE_URL}/api/v1/auth/refresh`, { refreshToken }, {
      headers: { 'ngrok-skip-browser-warning': 'true' },
      timeout: 15_000,
    })
    .then((res) => {
      storeSession(res.data);
      return res.data;
    })
    .catch((err: unknown) => {
      // Only a definitive "no" ends the session; a network blip keeps the refresh token for the next try.
      if (axios.isAxiosError(err) && err.response && err.response.status < 500) {
        clearSession();
      }
      throw err;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

interface RetriableConfig extends InternalAxiosRequestConfig {
  _retriedAfterRefresh?: boolean;
}

api.interceptors.response.use(undefined, async (error: AxiosError) => {
  const config = error.config as RetriableConfig | undefined;
  const isAuthCall = config?.url?.includes('/api/v1/auth/');
  if (error.response?.status === 401 && config && !config._retriedAfterRefresh && !isAuthCall && tokenStore.refresh()) {
    config._retriedAfterRefresh = true;
    const tokens = await refreshSession();
    config.headers.set('Authorization', `Bearer ${tokens.accessToken}`);
    return api.request(config);   // same Idempotency-Key header: the retry is still the same logical request
  }
  throw error;
});
