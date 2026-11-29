/** Integer paise only, like the backend. 123456 -> "₹1,234.56". */
export function formatPaise(paise: number): string {
  if (!Number.isSafeInteger(paise)) {
    throw new Error(`paise must be a safe integer, got ${paise}`);
  }
  const abs = Math.abs(paise);
  const rupees = String(Math.trunc(abs / 100));
  // Indian grouping by hand (Hermes' Intl support varies by build): last 3 digits, then pairs.
  const last3 = rupees.slice(-3);
  const rest = rupees.slice(0, -3).replace(/\B(?=(\d{2})+(?!\d))/g, ',');
  const grouped = rest ? `${rest},${last3}` : last3;
  return `${paise < 0 ? '-' : ''}₹${grouped}.${String(abs % 100).padStart(2, '0')}`;
}

const pad = (n: number) => String(n).padStart(2, '0');
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const IST_OFFSET_MS = 330 * 60_000;

/** "29 Nov 2026, 21:05" in IST, independent of the phone's time zone (receipts must match the SMS). */
export function formatIst(iso: string | null | undefined): string {
  if (!iso) {
    return '—';
  }
  const d = new Date(new Date(iso).getTime() + IST_OFFSET_MS);
  return `${d.getUTCDate()} ${MONTHS[d.getUTCMonth()]} ${d.getUTCFullYear()}, ${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}`;
}

/** "21:05" in IST, for "as of" stamps. */
export function formatIstTime(epochMs: number): string {
  const d = new Date(epochMs + IST_OFFSET_MS);
  return `${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}`;
}

/** +91 followed by 10 digits starting 6-9 (same rule as identity-service). */
export function normalisePhone(input: string): string | null {
  const digits = input.replace(/[\s-]/g, '');
  const m = /^(?:\+91|91|0)?([6-9]\d{9})$/.exec(digits);
  return m ? `+91${m[1]}` : null;
}
