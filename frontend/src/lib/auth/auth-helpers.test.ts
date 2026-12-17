import { describe, expect, it } from 'vitest';

import {
  clearRefreshToken,
  getRefreshToken,
  REFRESH_TOKEN_KEY,
  setRefreshToken,
} from '@/lib/auth/tokens';
import { decodeJwtPayload, getTokenExpiryMs, getTokenSubject } from '@/lib/auth/jwt';
import { makeFakeToken } from '@/test/fake-token';

describe('refresh token storage', () => {
  it('stores the refresh token in sessionStorage only', () => {
    setRefreshToken('refresh-abc');
    expect(getRefreshToken()).toBe('refresh-abc');
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBe('refresh-abc');
    expect(window.localStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    clearRefreshToken();
    expect(getRefreshToken()).toBeNull();
  });
});

describe('jwt display helpers', () => {
  it('decodes the payload without verifying a signature', () => {
    const token = makeFakeToken({ sub: 'operator', roles: ['OPERATOR'], exp: 1_900_000_000 });
    const claims = decodeJwtPayload(token);
    expect(claims?.sub).toBe('operator');
    expect(claims?.roles).toEqual(['OPERATOR']);
    expect(getTokenSubject(token)).toBe('operator');
    expect(getTokenExpiryMs(token)).toBe(1_900_000_000_000);
  });

  it('returns null for missing or malformed tokens', () => {
    expect(decodeJwtPayload(null)).toBeNull();
    expect(decodeJwtPayload('not-a-jwt')).toBeNull();
    expect(decodeJwtPayload('a.%%%%.c')).toBeNull();
    expect(decodeJwtPayload('a.b.c')).toBeNull();
    expect(getTokenSubject('')).toBeNull();
    expect(getTokenExpiryMs('a.b.c')).toBeNull();
  });
});
