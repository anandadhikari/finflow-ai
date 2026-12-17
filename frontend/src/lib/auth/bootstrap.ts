import { normalizeApiError } from '@/lib/api/errors';
import { refreshSession, resetRefreshQueue } from '@/lib/api/refresh';
import { getRefreshToken } from '@/lib/auth/tokens';
import { useAuthStore } from '@/stores/auth-store';

let bootstrapPromise: Promise<void> | null = null;

async function runBootstrap(): Promise<void> {
  const store = useAuthStore.getState();
  if (store.status === 'authenticated') return;
  const refreshToken = getRefreshToken();
  if (!refreshToken) {
    store.setStatus('anonymous');
    return;
  }
  try {
    await refreshSession();
  } catch (error) {
    const normalized = normalizeApiError(error);
    if (normalized.status === 401 || normalized.status === 400) {
      useAuthStore.getState().clearSession();
      useAuthStore.getState().setNotice('expired');
    } else {
      // Keep the refresh token for the explicit retry on the login page; no automatic loop.
      useAuthStore.getState().setStatus('anonymous');
      useAuthStore.getState().setNotice('unavailable');
    }
  }
}

/** Restore the session from the refresh token once on app start. */
export function bootstrapSession(): Promise<void> {
  if (!bootstrapPromise) {
    bootstrapPromise = runBootstrap().finally(() => {
      bootstrapPromise = null;
    });
  }
  return bootstrapPromise;
}

/** Retry a bootstrap that failed because the revocation store was unavailable. */
export function retryBootstrapSession(): Promise<void> {
  resetRefreshQueue();
  return bootstrapSession();
}
