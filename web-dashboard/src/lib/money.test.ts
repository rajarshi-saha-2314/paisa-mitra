import { describe, expect, it } from 'vitest';
import { formatPaise, parseRupees } from './money';

describe('formatPaise', () => {
  it('formats with Indian digit grouping and two decimals', () => {
    expect(formatPaise(0)).toBe('₹0.00');
    expect(formatPaise(5)).toBe('₹0.05');
    expect(formatPaise(123_456)).toBe('₹1,234.56');
    expect(formatPaise(1_000_000_00)).toBe('₹10,00,000.00');
    expect(formatPaise(-1_397)).toBe('-₹13.97');
  });

  it('refuses non-integers instead of rounding money silently', () => {
    expect(() => formatPaise(10.5)).toThrow();
  });
});

describe('parseRupees', () => {
  it('uses string arithmetic, so binary floating point never leaks in', () => {
    expect(parseRupees('0.29')).toBe(29);      // parseFloat('0.29') * 100 === 28.999999999999996
    expect(parseRupees('1.1')).toBe(110);
    expect(parseRupees('19.99')).toBe(1_999);
    expect(parseRupees('₹ 1,250.50')).toBe(125_050);
  });

  it('rejects zero, negatives, three decimals, junk and amounts over the cap', () => {
    for (const bad of ['', '0', '0.00', '-5', '1.234', 'abc', '1e3', '10000001', '.5']) {
      expect(parseRupees(bad)).toBeNull();
    }
    expect(parseRupees('1000000')).toBe(100_000_000);
  });
});
