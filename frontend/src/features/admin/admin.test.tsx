import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS, mockState } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('admin operations', () => {
  it('validates requeue ids and sends the chosen owner endpoint', async () => {
    signInAs(['ADMIN'], 'admin');
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Admin operations' }),
    ).toBeInTheDocument();

    const idsField = screen.getByLabelText(/Event IDs/);
    await user.type(idsField, 'not-a-uuid');
    await user.click(screen.getByRole('button', { name: 'Requeue outbox events' }));
    expect(await screen.findByText(/Invalid UUID values/)).toBeInTheDocument();

    await user.clear(idsField);
    await user.type(idsField, `${IDS.event}\n${IDS.result}`);
    await user.selectOptions(screen.getByLabelText('Outbox owner'), 'payments');
    await user.click(screen.getByRole('button', { name: 'Requeue outbox events' }));
    const dialog = await screen.findByRole('dialog', { name: 'Requeue outbox events?' });
    await user.click(within(dialog).getByRole('button', { name: 'Requeue outbox events' }));
    expect(await screen.findByText('Requeue completed (audited)')).toBeInTheDocument();
    expect(screen.getByText('Requested')).toBeInTheDocument();
    expect(mockState.requeueCalls[0]?.path).toBe('/api/v1/admin/outbox/payments/requeue');
    expect(mockState.requeueCalls[0]?.body).toEqual({ eventIds: [IDS.event, IDS.result] });
  });

  it('maps all four dead-letter consumers to their real endpoints', async () => {
    signInAs(['ADMIN'], 'admin');
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    await screen.findByRole('heading', { level: 1, name: 'Admin operations' });
    await user.click(screen.getByRole('tab', { name: 'Dead-letter replay' }));

    const consumerSelect = screen.getByLabelText('Consumer mapping');
    const maxField = screen.getByLabelText(/Max records/);
    await user.type(maxField, '50');

    const cases: { consumer: string; path: string }[] = [
      { consumer: 'payment-service', path: '/api/v1/admin/dlt/replay' },
      { consumer: 'transaction-service', path: '/api/v1/admin/dlt/payment-events/replay' },
      { consumer: 'reconciliation-service', path: '/api/v1/admin/dlt/transaction-events/replay' },
      { consumer: 'notification-service', path: '/api/v1/admin/dlt/reconciliation-events/replay' },
    ];

    for (const testCase of cases) {
      await user.selectOptions(consumerSelect, testCase.consumer);
      await user.click(screen.getByRole('button', { name: 'Replay records' }));
      const dialog = await screen.findByRole('dialog', { name: 'Replay dead-letter records?' });
      await user.click(within(dialog).getByRole('button', { name: 'Replay records' }));
      await waitFor(() =>
        expect(mockState.replayCalls.some((call) => call.path === testCase.path)).toBe(true),
      );
      expect(await screen.findByText('Replay completed (audited)')).toBeInTheDocument();
    }
    expect(mockState.replayCalls).toHaveLength(4);
    expect(mockState.replayCalls[0]?.body).toEqual({ maxRecords: 50 });
  });

  it('rejects an out-of-range maxRecords value', async () => {
    signInAs(['ADMIN'], 'admin');
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    await screen.findByRole('heading', { level: 1, name: 'Admin operations' });
    await user.click(screen.getByRole('tab', { name: 'Dead-letter replay' }));
    await user.type(screen.getByLabelText(/Max records/), '5000');
    await user.click(screen.getByRole('button', { name: 'Replay records' }));
    expect(
      await screen.findByText(/maxRecords must be a whole number from 1 to 1000/),
    ).toBeInTheDocument();
  });

  it('confirms a projection rebuild and shows the result', async () => {
    signInAs(['ADMIN'], 'admin');
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    await screen.findByRole('heading', { level: 1, name: 'Admin operations' });
    await user.click(screen.getByRole('tab', { name: 'Projection rebuild' }));
    await user.click(screen.getByRole('button', { name: 'Rebuild projection' }));
    const dialog = await screen.findByRole('dialog', {
      name: 'Rebuild the reconciliation projection?',
    });
    await user.click(within(dialog).getByRole('button', { name: 'Rebuild projection' }));
    expect(await screen.findByText('Projection rebuild completed (audited)')).toBeInTheDocument();
    expect(mockState.rebuildCalls).toBe(1);
    expect(screen.getByText('12')).toBeInTheDocument();
  });

  it('shows a failure alert when the rebuild reports failed events', async () => {
    signInAs(['ADMIN'], 'admin');
    server.use(
      http.post('*/api/v1/admin/projection/rebuild', () =>
        HttpResponse.json({
          rebuildId: 'eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee',
          eventsApplied: 10,
          failedEvents: 2,
          status: 'FAILED',
        }),
      ),
    );
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    await screen.findByRole('heading', { level: 1, name: 'Admin operations' });
    await user.click(screen.getByRole('tab', { name: 'Projection rebuild' }));
    await user.click(screen.getByRole('button', { name: 'Rebuild projection' }));
    const dialog = await screen.findByRole('dialog', {
      name: 'Rebuild the reconciliation projection?',
    });
    await user.click(within(dialog).getByRole('button', { name: 'Rebuild projection' }));
    expect(await screen.findByText('Rebuild finished with failed events')).toBeInTheDocument();
  });

  it('shows an API error with the correlation id', async () => {
    signInAs(['ADMIN'], 'admin');
    server.use(
      http.post('*/api/v1/admin/outbox/:owner/requeue', () =>
        HttpResponse.json(
          { status: 503, message: 'Database unavailable' },
          { status: 503, headers: { 'X-Correlation-Id': 'corr-admin' } },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp(['/admin/operations']);
    await screen.findByRole('heading', { level: 1, name: 'Admin operations' });
    await user.type(screen.getByLabelText(/Event IDs/), IDS.event);
    await user.click(screen.getByRole('button', { name: 'Requeue outbox events' }));
    const dialog = await screen.findByRole('dialog', { name: 'Requeue outbox events?' });
    await user.click(within(dialog).getByRole('button', { name: 'Requeue outbox events' }));
    expect(await screen.findByText('Requeue failed')).toBeInTheDocument();
    expect(screen.getByText(/correlation corr-admin/)).toBeInTheDocument();
  });
});
