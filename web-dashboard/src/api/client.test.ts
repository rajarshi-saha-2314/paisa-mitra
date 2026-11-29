import axios, { AxiosError, AxiosHeaders, type InternalAxiosRequestConfig } from 'axios';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { api } from './client';
import { tokenStore } from './tokenStore';

function reply(config: InternalAxiosRequestConfig, status: number, data: unknown) {
  const response = { status, statusText: '', data, headers: new AxiosHeaders(), config };
  if (status >= 400) {
    return Promise.reject(new AxiosError('fail', 'ERR', config, undefined, response));
  }
  return Promise.resolve(response);
}

describe('api client session handling', () => {
  const refreshPost = vi.spyOn(axios, 'post');

  beforeEach(() => {
    sessionStorage.clear();
    tokenStore.setAccess('expired-access');
    tokenStore.setRefresh('refresh-1');
  });

  afterEach(() => {
    refreshPost.mockReset();
    api.defaults.adapter = undefined;
  });

  it('refreshes ONCE for concurrent 401s, then replays each request with its original Idempotency-Key', async () => {
    refreshPost.mockImplementation(async () => ({
      data: { accessToken: 'fresh-access', refreshToken: 'refresh-2', user: { id: 'u', role: 'AGENT', fullName: 'A' } },
    }));
    const seen: { auth: string; key: string | undefined }[] = [];
    api.defaults.adapter = (config) => {
      const auth = String(config.headers.get('Authorization'));
      seen.push({ auth, key: config.headers.get('Idempotency-Key') as string | undefined });
      return auth === 'Bearer fresh-access' ? reply(config, 200, { ok: true }) : reply(config, 401, { code: 'UNAUTHENTICATED' });
    };

    const results = await Promise.all([
      api.post('/api/v1/ledger/cash-ins', {}, { headers: { 'Idempotency-Key': 'k-1' } }),
      api.post('/api/v1/ledger/bill-payments', {}, { headers: { 'Idempotency-Key': 'k-2' } }),
      api.get('/api/v1/ledger/agents/me/float'),
    ]);

    expect(results.map((r) => r.status)).toEqual([200, 200, 200]);
    expect(refreshPost).toHaveBeenCalledTimes(1);   // a second refresh with refresh-1 would look like token reuse
    expect(tokenStore.refresh()).toBe('refresh-2');
    const retried = seen.filter((s) => s.auth === 'Bearer fresh-access').map((s) => s.key);
    expect(retried).toEqual(expect.arrayContaining(['k-1', 'k-2']));
  });

  it('ends the session when the refresh token is rejected', async () => {
    refreshPost.mockImplementation((url) => reply({ url, headers: new AxiosHeaders() } as InternalAxiosRequestConfig,
      401, { code: 'INVALID_REFRESH_TOKEN' }));
    api.defaults.adapter = (config) => reply(config, 401, { code: 'UNAUTHENTICATED' });

    await expect(api.get('/api/v1/ledger/agents/me/float')).rejects.toBeTruthy();
    expect(tokenStore.refresh()).toBeNull();
    expect(tokenStore.access()).toBeNull();
  });

  it('sends the ngrok interstitial-bypass header on every call', async () => {
    let header: unknown;
    api.defaults.adapter = (config) => {
      header = config.headers.get('ngrok-skip-browser-warning');
      return reply(config, 200, {});
    };
    await api.get('/api/v1/billers');
    expect(header).toBe('true');
  });
});
