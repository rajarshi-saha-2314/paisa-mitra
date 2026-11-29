import { API_BASE_URL, REQUEST_TIMEOUT_MS } from '../config';
import { ApiProblem } from './problem';
import { session } from './session';
import type { TokenResponse } from './types';

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT';
  body?: unknown;
  headers?: Record<string, string>;
  auth?: boolean;
}

/** ngrok's free tier serves an HTML warning page to clients without this header. */
const BASE_HEADERS = { Accept: 'application/json', 'ngrok-skip-browser-warning': 'true' };

async function raw<T>(path: string, { method = 'GET', body, headers = {}, auth = true }: RequestOptions): Promise<T> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const token = auth ? session.access() : null;
  let res: Response;
  try {
    res = await fetch(`${API_BASE_URL}${path}`, {
      method,
      headers: {
        ...BASE_HEADERS,
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...headers,
      },
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });
  } catch (e) {
    throw ApiProblem.network(e instanceof Error ? e.message : String(e));
  } finally {
    clearTimeout(timer);
  }
  if (res.status === 204) {
    return undefined as T;
  }
  const text = await res.text();
  let data: unknown = undefined;
  try {
    data = text ? JSON.parse(text) : undefined;
  } catch {
    // non-JSON (e.g. an HTML error page from a proxy)
  }
  if (!res.ok) {
    const p = (data ?? {}) as { code?: string; detail?: string; title?: string };
    throw new ApiProblem(res.status, p.code ?? `HTTP_${res.status}`, p.detail ?? p.title ?? '');
  }
  return data as T;
}

let refreshing: Promise<TokenResponse> | null = null;

/**
 * Single-flight: parallel 401s share ONE refresh. Two refreshes with the same token look like token theft to
 * identity-service, which then revokes the whole session.
 */
export function refreshSession(): Promise<TokenResponse> {
  const token = session.refresh();
  if (!token) {
    return Promise.reject(new ApiProblem(401, 'NO_SESSION', ''));
  }
  refreshing ??= raw<TokenResponse>('/api/v1/auth/refresh', { method: 'POST', body: { refreshToken: token }, auth: false })
    .then(async (tokens) => {
      await session.store(tokens);
      return tokens;
    })
    .catch(async (e: unknown) => {
      if (e instanceof ApiProblem && !e.transient) {
        await session.clear();   // definitively rejected: the session is over
      }
      throw e;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  try {
    return await raw<T>(path, options);
  } catch (e) {
    if (e instanceof ApiProblem && e.status === 401 && options.auth !== false && session.refresh()) {
      await refreshSession();
      return raw<T>(path, options);   // same headers, incl. any Idempotency-Key
    }
    throw e;
  }
}
