import axios from 'axios';

import { ENDPOINTS } from '@/lib/api/endpoints';
import { normalizeApiError } from '@/lib/api/errors';
import { getRefreshToken } from '@/lib/auth/tokens';
import { env } from '@/lib/config/env';
import { useAuthStore, type TokenResponse } from '@/stores/auth-store';

const rawHttp = axios.create({ baseURL: env.apiBaseUrl, timeout: 15_000 });

let refreshPromise: Promise<TokenResponse> | null = null;

async function doRefresh(): Promise<TokenResponse> {
  const refreshToken = getRefreshToken();
  if (!refreshToken) {
    throw normalizeApiError({ response: { status: 401, data: { message: 'No refresh token.' } } });
  }
  try {
    const response = await rawHttp.post<TokenResponse>(
      ENDPOINTS.auth.refresh,
      { refreshToken },
      { headers: { 'Content-Type': 'application/json' }, skipAuth: true, skipAuthRefresh: true },
    );
    const currentUsername = useAuthStore.getState().username;
    useAuthStore.getState().setSession(response.data, currentUsername);
    return response.data;
  } catch (error) {
    throw normalizeApiError(error);
  }
}

/**
 * Single-flight refresh: concurrent callers share one POST /auth/refresh.
 * Never called for the auth endpoints themselves (checked by the Axios interceptor).
 */
export function refreshSession(): Promise<TokenResponse> {
  if (!refreshPromise) {
    refreshPromise = doRefresh().finally(() => {
      refreshPromise = null;
    });
  }
  return refreshPromise;
}

export function resetRefreshQueue(): void {
  refreshPromise = null;
}
