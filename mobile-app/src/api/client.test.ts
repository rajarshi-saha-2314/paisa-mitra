jest.mock('expo-secure-store', () => {
  const data = new Map<string, string>();
  return {
    getItemAsync: jest.fn(async (k: string) => data.get(k) ?? null),
    setItemAsync: jest.fn(async (k: string, v: string) => { data.set(k, v); }),
    deleteItemAsync: jest.fn(async (k: string) => { data.delete(k); }),
    __data: data,
  };
});

import * as SecureStore from 'expo-secure-store';
import { request } from './client';
import { ApiProblem } from './problem';
import { session } from './session';
import type { TokenResponse } from './types';

const store = (SecureStore as unknown as { __data: Map<string, string> }).__data;

function tokens(n: number): TokenResponse {
  return {
    accessToken: `access-${n}`, expiresIn: 900, refreshToken: `refresh-${n}`, refreshExpiresIn: 604_800,
    user: { id: 'c-1', role: 'CUSTOMER', fullName: 'Asha Rao' },
  };
}

function json(status: number, body: unknown) {
  return Promise.resolve(new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } }));
}

describe('mobile API client', () => {
  const fetchMock = jest.fn();
  beforeAll(() => { globalThis.fetch = fetchMock as unknown as typeof fetch; });
  beforeEach(async () => {
    fetchMock.mockReset();
    await session.clear();
  });

  it('persists the refresh token in SecureStore only on a secured phone', async () => {
    await session.store(tokens(1), false);
    expect(store.size).toBe(0);
    await session.store(tokens(2), true);
    expect(store.get('pm.refresh')).toBe('refresh-2');
  });

  it('refreshes ONCE for parallel 401s and replays each call with its own headers (Idempotency-Key)', async () => {
    await session.store(tokens(1), true);
    let refreshes = 0;
    fetchMock.mockImplementation((url: string, init: RequestInit) => {
      const headers = init.headers as Record<string, string>;
      if (url.endsWith('/api/v1/auth/refresh')) {
        refreshes++;
        return json(200, tokens(2));
      }
      return headers.Authorization === 'Bearer access-2'
        ? json(200, { ok: true, key: headers['Idempotency-Key'] ?? null })
        : json(401, { code: 'UNAUTHENTICATED' });
    });

    const results = await Promise.all([
      request<{ key: string | null }>('/api/v1/me/preferences', { method: 'PUT', body: {}, headers: { 'Idempotency-Key': 'k-1' } }),
      request<{ key: string | null }>('/api/v1/ledger/customers/me/wallet'),
      request<{ key: string | null }>('/api/v1/ledger/transactions'),
    ]);

    expect(refreshes).toBe(1);
    expect(results[0].key).toBe('k-1');
    expect(store.get('pm.refresh')).toBe('refresh-2');   // rotated token persisted
  });

  it('ends the session when the refresh token is rejected, but keeps it on a network failure', async () => {
    await session.store(tokens(1), true);
    fetchMock.mockImplementation((url: string) => (url.endsWith('/refresh')
      ? Promise.reject(new TypeError('Network request failed'))
      : json(401, { code: 'UNAUTHENTICATED' })));
    await expect(request('/api/v1/ledger/customers/me/wallet')).rejects.toMatchObject({ status: 0 });
    expect(session.refresh()).toBe('refresh-1');   // offline: still logged in

    fetchMock.mockImplementation((url: string) => (url.endsWith('/refresh')
      ? json(401, { code: 'INVALID_REFRESH_TOKEN' })
      : json(401, { code: 'UNAUTHENTICATED' })));
    await expect(request('/api/v1/ledger/customers/me/wallet')).rejects.toBeInstanceOf(ApiProblem);
    expect(session.refresh()).toBeNull();
    expect(store.size).toBe(0);
  });

  it('sends the ngrok bypass header and maps ProblemDetail codes', async () => {
    fetchMock.mockImplementation(() => json(401, { code: 'INVALID_CREDENTIALS', detail: 'nope' }));
    await expect(request('/api/v1/auth/customer/login', { method: 'POST', body: {}, auth: false }))
      .rejects.toMatchObject({ status: 401, code: 'INVALID_CREDENTIALS', transient: false });
    expect((fetchMock.mock.calls[0][1] as RequestInit).headers).toMatchObject({ 'ngrok-skip-browser-warning': 'true' });
  });
});
