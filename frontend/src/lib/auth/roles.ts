export type AppRole = 'OPERATOR' | 'ADMIN' | 'SERVICE';

/**
 * ADMIN is a superset of OPERATOR for UI visibility. This is a presentation helper only;
 * the backend still enforces every request's role rules.
 */
export function hasRole(roles: readonly string[], required: AppRole): boolean {
  if (roles.includes(required)) return true;
  return required === 'OPERATOR' && roles.includes('ADMIN');
}

export function hasAnyRole(roles: readonly string[], requiredRoles: readonly AppRole[]): boolean {
  return requiredRoles.some((role) => hasRole(roles, role));
}
