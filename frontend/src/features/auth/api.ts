import { apiClient } from '@/lib/api/client';
import { ENDPOINTS } from '@/lib/api/endpoints';
import { getRefreshToken } from '@/lib/auth/tokens';
import type { TokenResponse } from '@/stores/auth-store';

export interface TokenRequest {
  username: string;
  password: string;
}

export async function loginRequest(payload: TokenRequest): Promise<TokenResponse> {
  const response = await apiClient.post<TokenResponse>(ENDPOINTS.auth.token, payload, {
    skipAuth: true,
    skipAuthRefresh: true,
  });
  return response.data;
}

export async function logoutRequest(): Promise<void> {
  const refreshToken = getRefreshToken();
  await apiClient.post(ENDPOINTS.auth.logout, refreshToken ? { refreshToken } : {}, {
    skipAuthRefresh: true,
  });
}
