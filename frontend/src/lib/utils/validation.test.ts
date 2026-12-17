import { renderHook, act } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { useCooldown } from '@/hooks/useCooldown';
import {
  buildQueryString,
  readEnumParam,
  readNumberParam,
  readParam,
  safeRedirect,
} from '@/lib/utils/search-params';
import {
  isoToLocalDateTimeInput,
  isValidUuid,
  localDateTimeToIso,
  parseUuidList,
  shortId,
} from '@/lib/utils/validation';
import { generateIdempotencyKey } from '@/lib/utils/idempotency';
import { env, isHttpUrl, normalizeBaseUrl, validateEnv } from '@/lib/config/env';
import { LIMITS } from '@/lib/constants/limits';

describe('validation helpers', () => {
  it('validates UUIDs and parses UUID lists', () => {
    expect(isValidUuid('1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33')).toBe(true);
    expect(isValidUuid('nope')).toBe(false);
    expect(isValidUuid(undefined)).toBe(false);
    const parsed = parseUuidList(
      '1f0c2a9e-5c8d-4d61-9d5e-0b8c2f7a1e33, bad\n11111111-1111-4111-8111-111111111111',
    );
    expect(parsed.ids).toHaveLength(2);
    expect(parsed.invalid).toEqual(['bad']);
  });

  it('shortens ids and converts local date-time values', () => {
    expect(shortId('1234567890')).toBe('12345678…');
    expect(shortId('short')).toBe('short');
    expect(shortId(null)).toBe('—');
    const iso = localDateTimeToIso('2026-12-17T10:15');
    expect(iso).not.toBeNull();
    expect(isoToLocalDateTimeInput(iso)).toBe('2026-12-17T10:15');
    expect(localDateTimeToIso('')).toBeNull();
    expect(localDateTimeToIso('bad')).toBeNull();
    expect(isoToLocalDateTimeInput('bad')).toBe('');
    expect(isoToLocalDateTimeInput(null)).toBe('');
  });
});

describe('search param helpers', () => {
  it('reads values with validation and fallbacks', () => {
    const params = new URLSearchParams('status=OPEN&page=3&size=50&days=12');
    expect(readParam(params, 'status')).toBe('OPEN');
    expect(readParam(params, 'missing')).toBeUndefined();
    expect(readEnumParam(params, 'status', ['OPEN', 'RESOLVED'] as const)).toBe('OPEN');
    expect(readEnumParam(params, 'missing', ['OPEN'] as const)).toBeUndefined();
    expect(readEnumParam(params, 'days', ['OPEN'] as const)).toBeUndefined();
    expect(readNumberParam(params, 'page', 0, { min: 0 })).toBe(3);
    expect(readNumberParam(params, 'size', 20, { allowed: [20, 50, 100] })).toBe(50);
    expect(readNumberParam(params, 'days', 7, { allowed: [7, 30, 90] })).toBe(7);
    expect(readNumberParam(params, 'page', 0, { max: 1 })).toBe(0);
  });

  it('builds sparse query strings', () => {
    expect(buildQueryString({ a: 1, b: '', c: null, d: undefined, e: 'x' })).toBe('a=1&e=x');
  });

  it('only allows same-origin redirect targets', () => {
    expect(safeRedirect(null)).toBe('/dashboard');
    expect(safeRedirect('/transactions?status=FAILED')).toBe('/transactions?status=FAILED');
    expect(safeRedirect('//evil.example')).toBe('/dashboard');
    expect(safeRedirect('https://evil.example')).toBe('/dashboard');
    expect(safeRedirect('/login')).toBe('/dashboard');
    expect(safeRedirect('/login?reason=expired')).toBe('/dashboard');
  });
});

describe('idempotency, env and limits', () => {
  it('generates unique non-empty keys', () => {
    const first = generateIdempotencyKey();
    const second = generateIdempotencyKey();
    expect(first.length).toBeGreaterThan(8);
    expect(first).not.toBe(second);
  });

  it('validates and normalizes the API base URL', () => {
    expect(normalizeBaseUrl('http://localhost:8080/')).toBe('http://localhost:8080');
    expect(isHttpUrl('http://localhost:8080')).toBe(true);
    expect(isHttpUrl('ftp://x')).toBe(false);
    expect(isHttpUrl('not a url')).toBe(false);
    expect(validateEnv('http://localhost:8080')).toEqual([]);
    expect(validateEnv('bad').length).toBe(1);
    expect(env.apiBaseUrl.startsWith('http')).toBe(true);
    expect(LIMITS.pageSizeDefault).toBe(20);
  });
});

describe('useCooldown', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('counts down to zero after start', () => {
    const { result } = renderHook(() => useCooldown());
    expect(result.current.isCoolingDown).toBe(false);
    act(() => result.current.start(2));
    expect(result.current.remaining).toBe(2);
    expect(result.current.isCoolingDown).toBe(true);
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(result.current.remaining).toBe(1);
    act(() => {
      vi.advanceTimersByTime(1000);
    });
    expect(result.current.remaining).toBe(0);
    expect(result.current.isCoolingDown).toBe(false);
  });
});
