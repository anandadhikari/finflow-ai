import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS } from '@/test/mocks/data';
import { signInAs } from '@/test/session';

describe('notifications', () => {
  it('lists notifications, filters by status and opens a detail page', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { router } = renderApp(['/notifications']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Notifications' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('High severity exception opened')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /send/i })).not.toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText('Status'), 'FAILED');
    await waitFor(() => expect(router.state.location.search).toContain('status=FAILED'));
    expect(await screen.findByText('77777777…')).toBeInTheDocument();
    expect(screen.queryByText('High severity exception opened')).not.toBeInTheDocument();

    await user.selectOptions(screen.getByLabelText('Status'), '');
    await waitFor(() => expect(router.state.location.search).toBe(''));
    expect(await screen.findByText('High severity exception opened')).toBeInTheDocument();
    await user.click(screen.getByText('High severity exception opened'));
    expect(await screen.findByText('Delivery facts')).toBeInTheDocument();
  });

  it('shows the plain-text body, failure alert and exception link on detail', async () => {
    signInAs(['OPERATOR']);
    renderApp([`/notifications/${IDS.notification}`]);
    expect(await screen.findByText('Delivery facts')).toBeInTheDocument();
    expect(
      screen.getByText('A high severity exception was opened for TXN-20261217-0001.'),
    ).toBeInTheDocument();
    expect(
      screen.getByRole('link', { name: /Open exception 66666666-6666-4666-8666-666666666666/ }),
    ).toHaveAttribute('href', `/reconciliation/exceptions/${IDS.exception}`);
  });

  it('shows the last delivery error for a failed notification', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/notifications/12121212-1212-4121-8121-121212121212']);
    expect(await screen.findByText('Delivery failure')).toBeInTheDocument();
    expect(screen.getByText('Connection refused')).toBeInTheDocument();
    expect(screen.getByText('Webhook delivery failed.')).toBeInTheDocument();
  });

  it('shows not-found for an unknown notification', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/notifications/00000000-0000-4000-8000-000000000999']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Notification not found' }),
    ).toBeInTheDocument();
  });
});
