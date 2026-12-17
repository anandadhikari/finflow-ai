import { create } from 'zustand';

import { clearRefreshToken, setRefreshToken } from '@/lib/auth/tokens';
import { getTokenExpiryMs, getTokenSubject } from '@/lib/auth/jwt';

export type AuthStatus = 'bootstrapping' | 'authenticated' | 'anonymous';
export type SessionNotice = 'expired' | 'unavailable' | null;

export interface TokenResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
  roles: string[];
}

interface AuthState {
  status: AuthStatus;
  username: string | null;
  roles: string[];
  accessToken: string | null;
  expiresAt: number | null;
  notice: SessionNotice;
  setSession: (tokens: TokenResponse, username?: string | null) => void;
  clearSession: () => void;
  setStatus: (status: AuthStatus) => void;
  setNotice: (notice: SessionNotice) => void;
}

export const useAuthStore = create<AuthState>((set) => ({
  // Starts as bootstrapping; app bootstrap resolves it to authenticated or anonymous.
  status: 'bootstrapping',
  username: null,
  roles: [],
  accessToken: null,
  expiresAt: null,
  notice: null,
  setSession: (tokens, username) => {
    setRefreshToken(tokens.refreshToken);
    const expiresAt =
      getTokenExpiryMs(tokens.accessToken) ?? Date.now() + Math.max(0, tokens.expiresIn) * 1000;
    set({
      status: 'authenticated',
      username: username || getTokenSubject(tokens.accessToken) || 'operator',
      roles: Array.isArray(tokens.roles) ? tokens.roles : [],
      accessToken: tokens.accessToken,
      expiresAt,
      notice: null,
    });
  },
  clearSession: () => {
    clearRefreshToken();
    set({
      status: 'anonymous',
      username: null,
      roles: [],
      accessToken: null,
      expiresAt: null,
    });
  },
  setStatus: (status) => set({ status }),
  setNotice: (notice) => set({ notice }),
}));
