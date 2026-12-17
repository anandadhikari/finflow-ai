/**
 * Build an unsigned, fake JWT-shaped string for UI display tests only.
 * It has no real signature and must never be used for authentication.
 */
export function makeFakeToken(payload: Record<string, unknown>): string {
  const encode = (value: unknown) =>
    btoa(JSON.stringify(value)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
  return `${encode({ alg: 'none', typ: 'JWT' })}.${encode(payload)}.fake-signature`;
}
