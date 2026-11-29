/** Business dates are Indian Standard Time, like the ledger and settlement jobs. */
export const BUSINESS_ZONE = 'Asia/Kolkata';

/** yyyy-MM-dd for "today" in IST. */
export function todayIst(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: BUSINESS_ZONE }).format(now);
}

/** yyyy-MM for the current month in IST. */
export function monthIst(now: Date = new Date()): string {
  return todayIst(now).slice(0, 7);
}

export function isTodayIst(iso: string, now: Date = new Date()): boolean {
  return todayIst(new Date(iso)) === todayIst(now);
}

const stamp = new Intl.DateTimeFormat('en-IN', {
  timeZone: BUSINESS_ZONE,
  day: '2-digit',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
});

export function formatStamp(iso: string | null | undefined): string {
  return iso ? stamp.format(new Date(iso)) : '—';
}
