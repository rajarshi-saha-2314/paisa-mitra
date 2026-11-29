import { STRINGS } from '../i18n/strings';
import { formatIst, formatPaise, normalisePhone } from './format';

describe('formatPaise', () => {
  it('uses Indian grouping without relying on Intl', () => {
    expect(formatPaise(0)).toBe('₹0.00');
    expect(formatPaise(99)).toBe('₹0.99');
    expect(formatPaise(123_456)).toBe('₹1,234.56');
    expect(formatPaise(12_345_678)).toBe('₹1,23,456.78');
    expect(formatPaise(10_000_000_000)).toBe('₹10,00,00,000.00');
    expect(formatPaise(-1_397)).toBe('-₹13.97');
  });

  it('refuses fractional paise', () => {
    expect(() => formatPaise(1.5)).toThrow();
  });
});

describe('formatIst', () => {
  it('shows Indian time regardless of the phone time zone', () => {
    expect(formatIst('2026-11-29T15:38:39Z')).toBe('29 Nov 2026, 21:08');
    expect(formatIst('2026-11-29T20:00:00Z')).toBe('30 Nov 2026, 01:30');   // date rolls over in IST
  });
});

describe('normalisePhone', () => {
  it('accepts common ways of typing an Indian mobile number', () => {
    for (const input of ['9812345678', '+919812345678', '919812345678', '09812345678', '98123 45678']) {
      expect(normalisePhone(input)).toBe('+919812345678');
    }
    for (const bad of ['', '12345', '5812345678', '+1 415 555 0100']) {
      expect(normalisePhone(bad)).toBeNull();
    }
  });
});

describe('translations', () => {
  it('has every English string in Hindi too', () => {
    expect(Object.keys(STRINGS.HI).sort()).toEqual(Object.keys(STRINGS.EN).sort());
    for (const v of Object.values(STRINGS.HI)) {
      expect(v.trim()).not.toBe('');
    }
  });
});
