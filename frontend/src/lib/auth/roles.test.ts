import { describe, expect, it } from 'vitest';

import { hasAnyRole, hasRole } from '@/lib/auth/roles';

describe('role helpers', () => {
  it('treats ADMIN as a superset of OPERATOR', () => {
    expect(hasRole(['ADMIN'], 'OPERATOR')).toBe(true);
    expect(hasRole(['ADMIN'], 'ADMIN')).toBe(true);
    expect(hasRole(['OPERATOR'], 'ADMIN')).toBe(false);
    expect(hasRole(['OPERATOR'], 'OPERATOR')).toBe(true);
  });

  it('checks any requested role and keeps SERVICE out of operator access', () => {
    expect(hasAnyRole(['OPERATOR'], ['ADMIN', 'OPERATOR'])).toBe(true);
    expect(hasAnyRole(['SERVICE'], ['OPERATOR'])).toBe(false);
    expect(hasAnyRole([], ['OPERATOR'])).toBe(false);
  });
});
