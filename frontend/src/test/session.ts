import { useAuthStore, type TokenResponse } from '@/stores/auth-store';
import { makeFakeToken } from '@/test/fake-token';

/** Put a fake authenticated session into the memory store for tests. */
export function signInAs(roles: string[] = ['OPERATOR'], username = 'operator'): TokenResponse {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const tokens: TokenResponse = {
    accessToken: makeFakeToken({
      sub: username,
      roles,
      token_use: 'access',
      exp: nowSeconds + 900,
      iat: nowSeconds,
    }),
    refreshToken: `test-refresh-${username}-session`,
    tokenType: 'Bearer',
    expiresIn: 900,
    roles,
  };
  useAuthStore.getState().setSession(tokens, username);
  return tokens;
}

export function resetAuthStore(): void {
  useAuthStore.setState({
    status: 'bootstrapping',
    username: null,
    roles: [],
    accessToken: null,
    expiresAt: null,
    notice: null,
  });
}
