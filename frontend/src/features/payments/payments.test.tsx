import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS, mockState } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('payment lookup', () => {
  it('validates the UUID and opens the payment detail page', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp(['/payments']);
    expect(await screen.findByRole('heading', { level: 1, name: 'Payments' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Open payment' }));
    expect(await screen.findByText('Enter a valid payment UUID.')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Payment ID/), IDS.payment);
    await user.click(screen.getByRole('button', { name: 'Open payment' }));
    expect(await screen.findByText('GW-REF-0001')).toBeInTheDocument();
    const recent = window.localStorage.getItem('finflow:recent-payment-ids');
    expect(recent).toContain(IDS.payment);
  });
});

describe('payment detail', () => {
  it('shows payment facts and attempts, and retries a failed payment', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp([`/payments/${IDS.payment}`]);
    expect(await screen.findByText('GW-REF-0001')).toBeInTheDocument();
    expect(screen.getByText('Attempt 1')).toBeInTheDocument();
    expect(screen.getByText('GATEWAY_TIMEOUT')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Retry payment' }));
    const dialog = await screen.findByRole('dialog', { name: 'Retry this payment?' });
    expect(within(dialog).getByText(/bounded by the payment attempt budget/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: 'Retry payment' }));
    expect((await screen.findAllByText('Succeeded')).length).toBeGreaterThan(0);
    expect(await screen.findByText('Attempt 2')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Retry payment' })).not.toBeInTheDocument();
    expect(mockState.payment.payment.status).toBe('SUCCEEDED');
  });

  it('explains a 503 circuit-open retry without claiming a charge', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/payments/:id/retry', () =>
        HttpResponse.json(
          { status: 503, message: 'Payment gateway circuit is open', path: '/retry' },
          { status: 503 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp([`/payments/${IDS.payment}`]);
    await screen.findByText('GW-REF-0001');
    await user.click(screen.getByRole('button', { name: 'Retry payment' }));
    const dialog = await screen.findByRole('dialog', { name: 'Retry this payment?' });
    await user.click(within(dialog).getByRole('button', { name: 'Retry payment' }));
    expect(
      await screen.findByText(/nothing was charged and the payment stays PENDING/),
    ).toBeInTheDocument();
  });

  it('shows not-found for an unknown payment id', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/payments/00000000-0000-4000-8000-000000000999']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Payment not found' }),
    ).toBeInTheDocument();
  });
});
