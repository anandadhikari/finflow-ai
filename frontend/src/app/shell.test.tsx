import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { signInAs } from '@/test/session';
import { THEME_STORAGE_KEY, useUiStore } from '@/stores/ui-store';

describe('application shell', () => {
  beforeEach(() => {
    useUiStore.setState({ theme: 'light', sidebarCollapsed: false });
  });

  it('redirects / to the dashboard and shows shell landmarks', async () => {
    signInAs(['OPERATOR', 'ADMIN'], 'admin');
    renderApp(['/']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Skip to content' })).toHaveAttribute('href', '#main');
    expect(screen.getByRole('main')).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Primary' })).toBeInTheDocument();
    expect(screen.getByRole('navigation', { name: 'Breadcrumb' })).toBeInTheDocument();
    await waitFor(() => expect(document.title).toBe('Dashboard · FinFlow AI'));
    expect(screen.getByRole('link', { name: 'Transactions' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Admin operations' })).toBeInTheDocument();
    expect(screen.getByText(/frontend v0\.1\.0/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Account menu for admin/ })).toBeInTheDocument();
  });

  it('hides admin operations from operators', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });
    expect(screen.queryByRole('link', { name: 'Admin operations' })).not.toBeInTheDocument();
  });

  it('navigates with the sidebar and updates the route, breadcrumb and title', async () => {
    const user = userEvent.setup();
    signInAs(['OPERATOR']);
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });

    await user.click(screen.getByRole('link', { name: 'Transactions' }));
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Transactions' }),
    ).toBeInTheDocument();
    expect(document.title).toBe('Transactions · FinFlow AI');
    const breadcrumb = screen.getByRole('navigation', { name: 'Breadcrumb' });
    expect(within(breadcrumb).getByRole('link', { name: 'Dashboard' })).toHaveAttribute(
      'href',
      '/dashboard',
    );
    expect(within(breadcrumb).getByText('Transactions')).toHaveAttribute('aria-current', 'page');
  });

  it('cycles light, dark and system themes and persists the choice', async () => {
    const user = userEvent.setup();
    signInAs(['OPERATOR']);
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });

    const themeButton = screen.getByRole('button', { name: /Theme: Light/ });
    expect(document.documentElement).not.toHaveClass('dark');

    await user.click(themeButton);
    expect(useUiStore.getState().theme).toBe('dark');
    expect(document.documentElement).toHaveClass('dark');
    expect(window.localStorage.getItem(THEME_STORAGE_KEY)).toBe('"dark"');
    expect(screen.getByRole('button', { name: /Theme: Dark/ })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Theme: Dark/ }));
    expect(useUiStore.getState().theme).toBe('system');
    expect(screen.getByRole('button', { name: /Theme: System/ })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Theme: System/ }));
    expect(useUiStore.getState().theme).toBe('light');
    expect(document.documentElement).not.toHaveClass('dark');
  });

  it('collapses and expands the desktop sidebar', async () => {
    const user = userEvent.setup();
    signInAs(['OPERATOR']);
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });

    await user.click(screen.getByRole('button', { name: 'Collapse sidebar' }));
    expect(useUiStore.getState().sidebarCollapsed).toBe(true);
    const expandButton = screen.getByRole('button', { name: 'Expand sidebar' });
    expect(expandButton).toHaveAttribute('aria-pressed', 'true');
    await user.click(expandButton);
    expect(useUiStore.getState().sidebarCollapsed).toBe(false);
  });

  it('opens the mobile navigation sheet and closes it after navigation', async () => {
    const user = userEvent.setup();
    signInAs(['OPERATOR']);
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });

    await user.click(screen.getByRole('button', { name: 'Open navigation' }));
    const dialog = await screen.findByRole('dialog', { name: 'Navigation' });
    await user.click(within(dialog).getByRole('link', { name: 'Payments' }));
    expect(await screen.findByRole('heading', { level: 1, name: 'Payments' })).toBeInTheDocument();
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('renders the real login form with AuthLayout when signed out', async () => {
    renderApp(['/login']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' }),
    ).toBeInTheDocument();
    expect(document.title).toBe('Sign in · FinFlow AI');
    expect(screen.getByLabelText(/Username/)).toBeInTheDocument();
    expect(screen.getByLabelText(/Password/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sign in' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Skip to content' })).toHaveAttribute('href', '#main');
  });

  it('renders the forbidden page for a signed-in user', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/forbidden']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'You do not have access' }),
    ).toBeInTheDocument();
    expect(document.title).toBe('Access denied · FinFlow AI');
    expect(screen.getByRole('link', { name: 'Back to dashboard' })).toHaveAttribute(
      'href',
      '/dashboard',
    );
  });

  it('renders the not-found page for an unknown route', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/does-not-exist']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Page not found' }),
    ).toBeInTheDocument();
    expect(document.title).toBe('Page not found · FinFlow AI');
    expect(screen.getByRole('link', { name: 'Back to dashboard' })).toHaveAttribute(
      'href',
      '/dashboard',
    );
  });
});
