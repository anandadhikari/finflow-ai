/**
 * JWT display helpers. The payload is decoded for display and expiry hints only.
 * The client never verifies the signature and never uses claims as the access control.
 */
export interface TokenClaims {
  sub?: string;
  iss?: string;
  roles?: string[];
  token_use?: string;
  iat?: number;
  exp?: number;
  jti?: string;
}

function decodeSegment(segment: string): unknown {
  const base64 = segment.replace(/-/g, '+').replace(/_/g, '/');
  const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
  const json = atob(padded);
  return JSON.parse(json) as unknown;
}

export function decodeJwtPayload(token: string | null | undefined): TokenClaims | null {
  if (!token) return null;
  const parts = token.split('.');
  if (parts.length < 2 || !parts[1]) return null;
  try {
    const payload = decodeSegment(parts[1]);
    if (typeof payload !== 'object' || payload === null) return null;
    return payload as TokenClaims;
  } catch {
    return null;
  }
}

export function getTokenSubject(token: string | null | undefined): string | null {
  const subject = decodeJwtPayload(token)?.sub;
  return typeof subject === 'string' && subject !== '' ? subject : null;
}

export function getTokenExpiryMs(token: string | null | undefined): number | null {
  const exp = decodeJwtPayload(token)?.exp;
  return typeof exp === 'number' ? exp * 1000 : null;
}
