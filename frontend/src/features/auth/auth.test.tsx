import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { apiClient } from '@/lib/api/client';
import { REFRESH_TOKEN_KEY } from '@/lib/auth/tokens';
import { useAuthStore } from '@/stores/auth-store';
import { renderApp } from '@/test/render';
import { IDS, issueTokens, mockState } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { resetAuthStore, signInAs } from '@/test/session';

describe('login', () => {
  it('validates fields, signs in and returns to the safe from target', async () => {
    const user = userEvent.setup();
    renderApp(['/login?from=%2Ftransactions']);
    await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' });

    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findAllByText('Enter your username.')).not.toHaveLength(0);
    expect(screen.getByText('Enter your password.')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Username/), 'operator');
    await user.type(screen.getByLabelText(/Password/), 'secret');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));

    expect(
      await screen.findByRole('heading', { level: 1, name: 'Transactions' }),
    ).toBeInTheDocument();
    expect(useAuthStore.getState().status).toBe('authenticated');
    expect(useAuthStore.getState().username).toBe('operator');
    expect(useAuthStore.getState().roles).toEqual(['OPERATOR']);
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).not.toBeNull();
    expect(window.localStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    expect(JSON.stringify({ ...window.localStorage })).not.toContain('token');
    expect(useAuthStore.getState().accessToken).not.toBeNull();
  });

  it('shows the backend message for invalid credentials', async () => {
    const user = userEvent.setup();
    renderApp(['/login']);
    await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' });
    await user.type(screen.getByLabelText(/Username/), 'operator');
    await user.type(screen.getByLabelText(/Password/), 'wrong');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByText('Invalid username or password')).toBeInTheDocument();
    expect(useAuthStore.getState().status).toBe('anonymous');
  });

  it('maps 400 fieldErrors onto the login fields', async () => {
    server.use(
      http.post('*/api/v1/auth/token', () =>
        HttpResponse.json(
          {
            status: 400,
            error: 'Bad Request',
            message: 'Validation failed',
            path: '/api/v1/auth/token',
            fieldErrors: [{ field: 'username', message: 'must not be blank' }],
          },
          { status: 400 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp(['/login']);
    await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' });
    await user.type(screen.getByLabelText(/Username/), 'operator');
    await user.type(screen.getByLabelText(/Password/), 'secret');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(await screen.findByText('must not be blank')).toBeInTheDocument();
  });

  it('shows the session-expired notice from the URL or store', async () => {
    renderApp(['/login?reason=session-expired']);
    expect(await screen.findByText('Your session ended')).toBeInTheDocument();
  });

  it('redirects an already signed-in user away from /login', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/login?from=%2Fpayments']);
    expect(await screen.findByRole('heading', { level: 1, name: 'Payments' })).toBeInTheDocument();
  });

  it('redirects to login with a safe from target when signed out', async () => {
    const { router } = renderApp(['/transactions?status=FAILED']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/login');
    expect(router.state.location.search).toContain('from=%2Ftransactions%3Fstatus%3DFAILED');
  });

  it('ignores an external from target after login', async () => {
    const user = userEvent.setup();
    renderApp(['/login?from=%2F%2Fevil.example']);
    await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' });
    await user.type(screen.getByLabelText(/Username/), 'operator');
    await user.type(screen.getByLabelText(/Password/), 'secret');
    await user.click(screen.getByRole('button', { name: 'Sign in' }));
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeInTheDocument();
  });
});

describe('session bootstrap', () => {
  it('restores the session from a stored refresh token', async () => {
    const tokens = issueTokens('operator', ['OPERATOR']);
    window.sessionStorage.setItem(REFRESH_TOKEN_KEY, tokens.refreshToken);
    resetAuthStore();
    renderApp(['/dashboard']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeInTheDocument();
    expect(mockState.refreshCalls).toBe(1);
    expect(useAuthStore.getState().username).toBe('operator');
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).not.toBe(tokens.refreshToken);
  });

  it('clears the session and shows the expired notice when refresh returns 401', async () => {
    window.sessionStorage.setItem(REFRESH_TOKEN_KEY, 'invalid-refresh-token');
    resetAuthStore();
    renderApp(['/dashboard']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('Your session ended')).toBeInTheDocument();
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    expect(mockState.refreshCalls).toBe(1);
  });

  it('shows a retry notice and keeps the token when refresh returns 503', async () => {
    server.use(
      http.post('*/api/v1/auth/refresh', () =>
        HttpResponse.json(
          { status: 503, message: 'Revocation store is unavailable; retry later' },
          { status: 503 },
        ),
      ),
    );
    window.sessionStorage.setItem(REFRESH_TOKEN_KEY, 'keep-this-token');
    resetAuthStore();
    renderApp(['/dashboard']);
    expect(await screen.findByText('Session store unavailable')).toBeInTheDocument();
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBe('keep-this-token');
    expect(mockState.refreshCalls).toBe(0);
    expect(screen.getByRole('button', { name: 'Retry restore' })).toBeInTheDocument();
  });
});

describe('refresh queue', () => {
  it('refreshes once for two concurrent 401 responses and replays both once', async () => {
    const tokens = issueTokens('operator', ['OPERATOR']);
    useAuthStore.getState().setSession(tokens, 'operator');
    const oldAccess = tokens.accessToken;
    server.use(
      http.get('*/api/v1/transactions', ({ request }) => {
        if (request.headers.get('authorization') === `Bearer ${oldAccess}`) {
          return HttpResponse.json({ status: 401, message: 'Unauthorized' }, { status: 401 });
        }
        return HttpResponse.json({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }),
      http.get('*/api/v1/notifications', ({ request }) => {
        if (request.headers.get('authorization') === `Bearer ${oldAccess}`) {
          return HttpResponse.json({ status: 401, message: 'Unauthorized' }, { status: 401 });
        }
        return HttpResponse.json({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
      }),
    );

    const [first, second] = await Promise.all([
      apiClient.get('/api/v1/transactions?page=0&size=20'),
      apiClient.get('/api/v1/notifications?page=0&size=20'),
    ]);
    expect(first.status).toBe(200);
    expect(second.status).toBe(200);
    expect(mockState.refreshCalls).toBe(1);
    expect(useAuthStore.getState().accessToken).not.toBe(oldAccess);
  });

  it('clears the session when refresh fails with 401 and does not loop', async () => {
    const tokens = issueTokens('operator', ['OPERATOR']);
    useAuthStore.getState().setSession(tokens, 'operator');
    mockState.refreshTokens.clear();
    server.use(
      http.get('*/api/v1/transactions', () =>
        HttpResponse.json({ status: 401, message: 'Unauthorized' }, { status: 401 }),
      ),
    );
    await expect(apiClient.get('/api/v1/transactions?page=0&size=20')).rejects.toMatchObject({
      status: 401,
    });
    expect(mockState.refreshCalls).toBe(1);
    expect(useAuthStore.getState().status).toBe('anonymous');
    expect(useAuthStore.getState().notice).toBe('expired');
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
  });

  it('does not refresh for auth endpoints', async () => {
    server.use(
      http.post('*/api/v1/auth/token', () =>
        HttpResponse.json(
          { status: 401, message: 'Invalid username or password' },
          { status: 401 },
        ),
      ),
    );
    await expect(
      apiClient.post('/api/v1/auth/token', { username: 'a', password: 'b' }, { skipAuth: true }),
    ).rejects.toMatchObject({ status: 401 });
    expect(mockState.refreshCalls).toBe(0);
  });
});

describe('role guards and logout', () => {
  it('blocks an operator from admin operations', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/admin/operations']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'You do not have access' }),
    ).toBeInTheDocument();
    expect(screen.queryByRole('heading', { name: 'Admin operations' })).not.toBeInTheDocument();
  });

  it('allows an admin to open admin operations', async () => {
    signInAs(['ADMIN'], 'admin');
    renderApp(['/admin/operations']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Admin operations' }),
    ).toBeInTheDocument();
  });

  it('signs out and clears state, cache keys and storage on success', async () => {
    const user = userEvent.setup();
    const tokens = issueTokens('operator', ['OPERATOR']);
    useAuthStore.getState().setSession(tokens, 'operator');
    window.localStorage.setItem('finflow:recent-batches', '[]');
    const { router } = renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });

    await user.click(screen.getByRole('button', { name: /Account menu for operator/ }));
    const menuItem = await screen.findByRole('menuitem', { name: /Sign out/ });
    await user.click(menuItem);
    const dialog = await screen.findByRole('dialog', { name: 'Sign out of FinFlow AI?' });
    await user.click(within(dialog).getByRole('button', { name: 'Sign out' }));

    await waitFor(() => expect(router.state.location.pathname).toBe('/login'));
    expect(useAuthStore.getState().status).toBe('anonymous');
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    expect(window.localStorage.getItem('finflow:recent-batches')).toBeNull();
  });

  it('still clears local state when logout returns 503', async () => {
    server.use(
      http.post('*/api/v1/auth/logout', () =>
        HttpResponse.json(
          { status: 503, message: 'Revocation store is unavailable' },
          { status: 503 },
        ),
      ),
    );
    const user = userEvent.setup();
    useAuthStore.getState().setSession(issueTokens('operator', ['OPERATOR']), 'operator');
    const { router } = renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });
    await user.click(screen.getByRole('button', { name: /Account menu for operator/ }));
    await user.click(await screen.findByRole('menuitem', { name: /Sign out/ }));
    const dialog = await screen.findByRole('dialog', { name: 'Sign out of FinFlow AI?' });
    await user.click(within(dialog).getByRole('button', { name: 'Sign out' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'));
    expect(useAuthStore.getState().status).toBe('anonymous');
    expect(window.sessionStorage.getItem(REFRESH_TOKEN_KEY)).toBeNull();
    expect(await screen.findByText('Signed out locally')).toBeInTheDocument();
  });
});

// Keep fixture ids referenced so the mock data module stays part of this test's contract.
void IDS;
