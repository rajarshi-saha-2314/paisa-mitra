import { useCallback, useRef, useState } from 'react';
import { isAmbiguous, toProblem, type Problem } from './problem';

export interface IdempotentSubmitOptions {
  /** Automatic retries (same key) for ambiguous failures before handing back to the user. */
  maxAutoRetries?: number;
  /** Delay before an automatic retry when the server sent no Retry-After. */
  baseDelayMs?: number;
  sleep?: (ms: number) => Promise<void>;
}

const defaultSleep = (ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms));

/**
 * One Idempotency-Key per *logical* submission, not per HTTP request:
 *  - first submit of a form body -> new key
 *  - ambiguous failure (timeout, 5xx, 409 in-progress) -> retried automatically with the SAME key, and if the user
 *    presses submit again with the same body it still reuses the key, so the server replays instead of re-charging
 *  - success, a definitive rejection (4xx), or an edited body -> the next submit gets a fresh key
 */
export function useIdempotentSubmit<TBody, TResult>(
  send: (body: TBody, idempotencyKey: string) => Promise<TResult>,
  options: IdempotentSubmitOptions = {},
) {
  const { maxAutoRetries = 2, baseDelayMs = 1_000, sleep = defaultSleep } = options;
  const pendingKey = useRef<{ key: string; fingerprint: string } | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [problem, setProblem] = useState<Problem | null>(null);
  const [attempt, setAttempt] = useState(0);

  const submit = useCallback(
    async (body: TBody): Promise<TResult | undefined> => {
      const fingerprint = JSON.stringify(body);
      if (!pendingKey.current || pendingKey.current.fingerprint !== fingerprint) {
        pendingKey.current = { key: crypto.randomUUID(), fingerprint };
      }
      const { key } = pendingKey.current;
      setSubmitting(true);
      setProblem(null);
      try {
        for (let tryNo = 0; ; tryNo++) {
          setAttempt(tryNo);
          try {
            const result = await send(body, key);
            pendingKey.current = null;
            return result;
          } catch (error) {
            const p = toProblem(error);
            if (!isAmbiguous(p)) {
              pendingKey.current = null;   // definitively rejected: nothing happened, a fixed retry is a new request
              setProblem(p);
              return undefined;
            }
            if (tryNo >= maxAutoRetries) {
              setProblem(p);             // keep the key: pressing submit again is still the same request
              return undefined;
            }
            await sleep(p.retryAfterSeconds ? p.retryAfterSeconds * 1_000 : baseDelayMs * 2 ** tryNo);
          }
        }
      } finally {
        setSubmitting(false);
      }
    },
    [send, maxAutoRetries, baseDelayMs, sleep],
  );

  const reset = useCallback(() => {
    pendingKey.current = null;
    setProblem(null);
  }, []);

  return { submit, submitting, problem, attempt, reset, pendingKey: () => pendingKey.current?.key ?? null };
}
