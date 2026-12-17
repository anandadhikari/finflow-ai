import axios, { type AxiosError, type InternalAxiosRequestConfig } from 'axios';

import { AUTH_PATHS, ENDPOINTS } from '@/lib/api/endpoints';
import { ApiError, normalizeApiError } from '@/lib/api/errors';
import { refreshSession } from '@/lib/api/refresh';
import { notifySessionExpired } from '@/lib/auth/session-events';
import { getRefreshToken, setRefreshToken } from '@/lib/auth/tokens';
import { env } from '@/lib/config/env';
import { useAuthStore } from '@/stores/auth-store';

declare module 'axios' {
  export interface AxiosRequestConfig {
    skipAuth?: boolean;
    skipAuthRefresh?: boolean;
  }
}

interface RetriableConfig extends InternalAxiosRequestConfig {
  _retried?: boolean;
  _correlationId?: string;
}

function createCorrelationId(): string {
  try {
    return crypto.randomUUID();
  } catch {
    return `cid-${Date.now()}-${Math.random().toString(16).slice(2)}`;
  }
}

function isAuthPath(url: string | undefined): boolean {
  if (!url) return false;
  return AUTH_PATHS.some((path) => url === path || url.endsWith(path));
}

export const apiClient = axios.create({
  baseURL: env.apiBaseUrl,
  timeout: 15_000,
  headers: { 'Content-Type': 'application/json' },
});

apiClient.interceptors.request.use((config) => {
  const retriable = config as RetriableConfig;
  if (!retriable.skipAuth) {
    const token = useAuthStore.getState().accessToken;
    if (token) {
      retriable.headers.set('Authorization', `Bearer ${token}`);
    }
  }
  if (typeof FormData !== 'undefined' && retriable.data instanceof FormData) {
    // Let the browser/Axios set the multipart Content-Type with boundary.
    retriable.headers.delete('Content-Type');
  }
  if (!retriable.headers.has('X-Correlation-Id')) {
    const id = createCorrelationId();
    retriable.headers.set('X-Correlation-Id', id);
    retriable._correlationId = id;
  }
  return retriable;
});

async function handleUnauthorized(config: RetriableConfig, error: AxiosError): Promise<unknown> {
  const shouldRefresh =
    !config.skipAuthRefresh &&
    !config._retried &&
    !isAuthPath(config.url) &&
    error.response?.status === 401;

  if (shouldRefresh) {
    config._retried = true;
    try {
      const tokens = await refreshSession();
      config.headers.set('Authorization', `Bearer ${tokens.accessToken}`);
      return await apiClient.request(config);
    } catch (refreshError) {
      const normalized = normalizeApiError(refreshError);
      if (normalized.status === 401 || normalized.status === 400) {
        useAuthStore.getState().clearSession();
        useAuthStore.getState().setNotice('expired');
        notifySessionExpired();
        throw normalized;
      }
      // Refresh could not reach the revocation store. Clear the memory session but keep the
      // refresh token so the user can retry from the login page; never loop refresh requests.
      const keepToken = normalized.status === 503 || normalized.status === 0;
      const refreshToken = getRefreshToken();
      useAuthStore.getState().clearSession();
      if (keepToken) {
        if (refreshToken) setRefreshToken(refreshToken);
        useAuthStore.getState().setNotice('unavailable');
      }
      notifySessionExpired();
      throw normalized;
    }
  }

  const normalized = normalizeApiError(error);
  if (error.response?.status === 401 && !isAuthPath(config.url) && !config.skipAuthRefresh) {
    useAuthStore.getState().clearSession();
    useAuthStore.getState().setNotice('expired');
    notifySessionExpired();
  }
  throw normalized;
}

apiClient.interceptors.response.use(
  (response) => response,
  (error: unknown) => {
    if (axios.isAxiosError(error)) {
      const config = (error.config ?? {}) as RetriableConfig;
      if (error.response?.status === 401) {
        return handleUnauthorized(config, error);
      }
    }
    const normalized = error instanceof ApiError ? error : normalizeApiError(error);
    return Promise.reject(normalized);
  },
);

/** Forgot-password/refresh helpers need this so tests can inspect the active base URL. */
export const API_BASE_URL = env.apiBaseUrl;

export { ENDPOINTS };
