import { describe, expect, it } from 'vitest';

import { formatBytes, formatDateTime, formatMoney } from '@/lib/utils/format';

const normalizeSpaces = (text: string) => text.replace(/\s+/g, ' ');

describe('formatMoney', () => {
  it('formats numeric and decimal string values with the currency code', () => {
    expect(normalizeSpaces(formatMoney(2500, 'INR', 'en-IN'))).toBe('INR 2,500.00');
    expect(normalizeSpaces(formatMoney('1250.50', 'USD', 'en-US'))).toBe('USD 1,250.50');
  });

  it('returns an em dash for missing, empty or invalid values', () => {
    expect(formatMoney(null, 'INR')).toBe('—');
    expect(formatMoney(undefined, 'INR')).toBe('—');
    expect(formatMoney('', 'INR')).toBe('—');
    expect(formatMoney(100, null)).toBe('—');
    expect(formatMoney('not-a-number', 'INR')).toBe('—');
    expect(formatMoney(100, 'NOT-A-CURRENCY')).toBe('—');
  });
});

describe('formatDateTime', () => {
  it('formats an ISO instant and honours the time zone option', () => {
    const text = formatDateTime('2026-12-17T10:30:00.000Z', {
      locale: 'en-GB',
      timeZone: 'UTC',
    });
    expect(text).toContain('2026');
    expect(text).toContain('10:30');
    expect(text).toContain('UTC');
  });

  it('returns an em dash for empty or invalid values', () => {
    expect(formatDateTime(null)).toBe('—');
    expect(formatDateTime('')).toBe('—');
    expect(formatDateTime('not-a-date')).toBe('—');
    expect(formatDateTime(new Date('invalid'))).toBe('—');
  });
});

describe('formatBytes', () => {
  it('formats bytes, kilobytes and megabytes', () => {
    expect(formatBytes(512, 'en')).toBe('512 B');
    expect(formatBytes(1536, 'en')).toBe('1.5 KB');
    expect(formatBytes(5 * 1024 * 1024, 'en')).toBe('5 MB');
  });

  it('returns an em dash for missing or negative values', () => {
    expect(formatBytes(null)).toBe('—');
    expect(formatBytes(-1)).toBe('—');
  });
});
