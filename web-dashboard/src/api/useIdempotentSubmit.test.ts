import { act, renderHook } from '@testing-library/react';
import { AxiosError, AxiosHeaders } from 'axios';
import { describe, expect, it, vi } from 'vitest';
import { useIdempotentSubmit } from './useIdempotentSubmit';

const noSleep = () => Promise.resolve();

function httpError(status: number, code: string, retryAfter?: string): AxiosError {
  const headers = new AxiosHeaders(retryAfter ? { 'retry-after': retryAfter } : {});
  return new AxiosError('fail', 'ERR', undefined, undefined, {
    status, statusText: '', data: { code, title: code }, headers, config: { headers },
  });
}

const networkError = () => new AxiosError('Network Error', 'ERR_NETWORK');

describe('useIdempotentSubmit', () => {
  it('retries an ambiguous failure automatically with the SAME key', async () => {
    const send = vi.fn()
      .mockRejectedValueOnce(networkError())
      .mockRejectedValueOnce(httpError(409, 'IDEMPOTENCY_IN_PROGRESS', '1'))
      .mockResolvedValueOnce({ reference: 'TXN-1' });
    const { result } = renderHook(() => useIdempotentSubmit(send, { sleep: noSleep }));

    let out: unknown;
    await act(async () => { out = await result.current.submit({ amountPaise: 100 }); });

    expect(out).toEqual({ reference: 'TXN-1' });
    const keys = send.mock.calls.map((c) => c[1]);
    expect(keys).toHaveLength(3);
    expect(new Set(keys).size).toBe(1);
  });

  it('keeps the key after exhausting retries, so a manual retry still cannot double-charge', async () => {
    const send = vi.fn().mockRejectedValue(networkError());
    const { result } = renderHook(() => useIdempotentSubmit(send, { sleep: noSleep, maxAutoRetries: 1 }));

    await act(async () => { await result.current.submit({ amountPaise: 100 }); });
    expect(result.current.problem?.code).toBe('NETWORK_ERROR');
    send.mockResolvedValueOnce({ reference: 'TXN-1' });
    await act(async () => { await result.current.submit({ amountPaise: 100 }); });

    expect(new Set(send.mock.calls.map((c) => c[1])).size).toBe(1);
  });

  it('uses a fresh key after success, after a definitive rejection, and when the body changes', async () => {
    const send = vi.fn()
      .mockResolvedValueOnce({ reference: 'A' })
      .mockRejectedValueOnce(httpError(422, 'INSUFFICIENT_FLOAT'))
      .mockRejectedValueOnce(networkError())
      .mockResolvedValueOnce({ reference: 'B' });
    const { result } = renderHook(() => useIdempotentSubmit(send, { sleep: noSleep, maxAutoRetries: 0 }));

    await act(async () => { await result.current.submit({ amountPaise: 100 }); });   // success
    await act(async () => { await result.current.submit({ amountPaise: 100 }); });   // 422: definitive
    expect(result.current.problem?.code).toBe('INSUFFICIENT_FLOAT');
    await act(async () => { await result.current.submit({ amountPaise: 100 }); });   // ambiguous: key kept...
    await act(async () => { await result.current.submit({ amountPaise: 50 }); });    // ...but the body changed

    const keys = send.mock.calls.map((c) => c[1]);
    expect(new Set(keys).size).toBe(4);
  });

  it('does not retry definitive errors', async () => {
    const send = vi.fn().mockRejectedValue(httpError(400, 'VALIDATION_FAILED'));
    const { result } = renderHook(() => useIdempotentSubmit(send, { sleep: noSleep }));
    await act(async () => { await result.current.submit({ amountPaise: 1 }); });
    expect(send).toHaveBeenCalledTimes(1);
    expect(result.current.pendingKey()).toBeNull();
  });
});
