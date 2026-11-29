import { isAxiosError } from 'axios';

/** Every service answers errors as RFC 9457 ProblemDetail with a stable `code`; this is its client-side shape. */
export interface Problem {
  /** HTTP status, or 0 when no response arrived (network error, timeout). */
  status: number;
  code: string;
  title: string;
  detail: string;
  retryAfterSeconds: number | null;
}

/**
 * True when we cannot know whether the server acted on the request: no response at all, a gateway/upstream
 * failure, or the same idempotency key still being processed. Retrying with the SAME Idempotency-Key is safe.
 */
export function isAmbiguous(p: Problem): boolean {
  return p.status === 0 || p.status === 502 || p.status === 503 || p.status === 504
    || p.code === 'IDEMPOTENCY_IN_PROGRESS' || p.code === 'CONCURRENT_UPDATE' || p.status === 429;
}

export function toProblem(error: unknown): Problem {
  if (isAxiosError(error)) {
    const res = error.response;
    if (!res) {
      const timeout = error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT';
      return {
        status: 0,
        code: timeout ? 'CLIENT_TIMEOUT' : 'NETWORK_ERROR',
        title: timeout ? 'No answer in time' : 'Network problem',
        detail: 'We could not reach the server, so we do not know whether the request went through.',
        retryAfterSeconds: null,
      };
    }
    const body = (res.data ?? {}) as Partial<Problem> & { message?: string };
    const retryAfter = Number(res.headers?.['retry-after']);
    return {
      status: res.status,
      code: body.code ?? `HTTP_${res.status}`,
      title: body.title ?? res.statusText ?? 'Request failed',
      detail: body.detail ?? body.message ?? '',
      retryAfterSeconds: Number.isFinite(retryAfter) && retryAfter > 0 ? retryAfter : null,
    };
  }
  return {
    status: -1,
    code: 'CLIENT_ERROR',
    title: 'Something went wrong',
    detail: error instanceof Error ? error.message : String(error),
    retryAfterSeconds: null,
  };
}

/** Friendlier copy for the codes an agent actually meets at the counter. */
const MESSAGES: Record<string, string> = {
  INSUFFICIENT_FLOAT: 'Not enough float. Ask ops for a top-up, or use a smaller amount.',
  INSUFFICIENT_BALANCE: "The customer's wallet balance is too low for this withdrawal.",
  KYC_LIMIT_EXCEEDED: "This would exceed the customer's KYC limit.",
  CASH_OUT_REQUIRES_FULL_KYC: 'Cash-out needs a FULL_KYC customer. Upgrade with biometric KYC first.',
  CUSTOMER_NOT_FOUND: 'No customer with that phone number.',
  LOOKUP_RATE_LIMITED: 'Too many lookups. Wait a minute and try again.',
  OTP_INVALID: 'Wrong OTP. Ask the customer to read it again.',
  OTP_EXPIRED: 'The OTP has expired. Start the cash-out again to send a new one.',
  OTP_ALREADY_USED: 'This OTP was already used.',
  OTP_ATTEMPTS_EXCEEDED: 'Too many wrong OTPs. This cash-out is cancelled; start again.',
  OTP_NOT_FOUND: 'No OTP is pending for this cash-out. Start again.',
  INVALID_ACCOUNT_REF: 'The biller rejected that account / consumer number.',
  BILLER_NOT_FOUND: 'Unknown biller.',
  BILLER_SERVICE_UNAVAILABLE: 'Billers are unreachable right now. Nothing was charged; try again shortly.',
  INVALID_CREDENTIALS: 'Wrong login ID or password.',
  ACCOUNT_LOCKED: 'Too many failed attempts. This account is temporarily locked.',
  ACCOUNT_SUSPENDED: 'This account is suspended.',
  RATE_LIMITED: 'Too many requests. Slow down for a moment.',
  ACCESS_DENIED: "Your role can't do that.",
};

export function describe(p: Problem): string {
  if (isAmbiguous(p) && (p.status === 0 || p.status >= 502)) {
    return 'No clear answer from the server. It is safe to retry: the same request will not be charged twice.';
  }
  return MESSAGES[p.code] ?? (p.detail || p.title);
}
