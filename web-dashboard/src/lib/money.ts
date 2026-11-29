/**
 * Money is integer paise end to end, exactly like the backend. Rupee strings typed by a person are parsed with
 * string arithmetic (never parseFloat), so "0.29" is 29 paise and not 28.999...
 */

const grouping = new Intl.NumberFormat('en-IN');

/** 123456 -> "₹1,234.56"; negative values keep their sign: -500 -> "-₹5.00". */
export function formatPaise(paise: number): string {
  if (!Number.isSafeInteger(paise)) {
    throw new Error(`paise must be a safe integer, got ${paise}`);
  }
  const abs = Math.abs(paise);
  const rupees = Math.trunc(abs / 100);
  const rest = abs % 100;
  return `${paise < 0 ? '-' : ''}₹${grouping.format(rupees)}.${String(rest).padStart(2, '0')}`;
}

/** Largest single amount the UI accepts (Rs 10,00,000), mirroring the ledger's sanity cap. */
export const MAX_AMOUNT_PAISE = 100_000_000;

/**
 * "1,234.5" -> 123450. Returns null for anything that isn't a positive amount with at most two decimals,
 * or that exceeds MAX_AMOUNT_PAISE.
 */
export function parseRupees(input: string): number | null {
  const cleaned = input.trim().replace(/,/g, '').replace(/^₹\s*/, '');
  const match = /^(\d{1,7})(?:\.(\d{1,2}))?$/.exec(cleaned);
  if (!match) {
    return null;
  }
  const paise = Number(match[1]) * 100 + Number((match[2] ?? '').padEnd(2, '0'));
  return paise > 0 && paise <= MAX_AMOUNT_PAISE ? paise : null;
}
