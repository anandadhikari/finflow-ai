/** Refresh token storage. The access token stays in memory only (see docs/SECURITY.md). */
export const REFRESH_TOKEN_KEY = 'finflow.auth.refresh_token';

export function getRefreshToken(): string | null {
  try {
    return window.sessionStorage.getItem(REFRESH_TOKEN_KEY);
  } catch {
    return null;
  }
}

export function setRefreshToken(token: string): void {
  try {
    window.sessionStorage.setItem(REFRESH_TOKEN_KEY, token);
  } catch {
    // sessionStorage can be unavailable; the in-memory session still works until reload.
  }
}

export function clearRefreshToken(): void {
  try {
    window.sessionStorage.removeItem(REFRESH_TOKEN_KEY);
  } catch {
    // Nothing to clear when storage is unavailable.
  }
}
