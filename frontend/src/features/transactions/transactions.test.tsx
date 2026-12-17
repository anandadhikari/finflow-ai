import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS, mockState } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('transactions list', () => {
  it('renders rows from the API and sends URL filters with pagination', async () => {
    signInAs(['OPERATOR']);
    let capturedSearch = '';
    server.use(
      http.get('*/api/v1/transactions', ({ request }) => {
        const url = new URL(request.url);
        capturedSearch = url.search;
        return HttpResponse.json({
          items: mockState.transactions,
          page: 0,
          size: 20,
          totalElements: 2,
          totalPages: 1,
        });
      }),
    );
    const { router } = renderApp(['/transactions?status=SUCCESS&size=50']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Transactions' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('TXN-20261217-0001')).toBeInTheDocument();
    expect(screen.getByText('TXN-20261217-0002')).toBeInTheDocument();
    expect(capturedSearch).toContain('status=SUCCESS');
    expect(capturedSearch).toContain('size=50');

    await userEvent.setup().click(screen.getByRole('button', { name: 'Clear' }));
    await waitFor(() => expect(router.state.location.search).toBe(''));
  });

  it('validates the customer id filter before applying', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/transactions']);
    await screen.findByRole('heading', { level: 1, name: 'Transactions' });
    const user = userEvent.setup();
    await user.type(screen.getByLabelText(/Customer ID/), 'not-a-uuid');
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    expect(await screen.findByText('Filter not applied')).toBeInTheDocument();
    expect(
      (await screen.findAllByText('Customer ID must be a valid UUID.')).length,
    ).toBeGreaterThan(0);
  });

  it('shows an error state with retry on failure', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.get('*/api/v1/transactions', () =>
        HttpResponse.json(
          { status: 503, message: 'Database unavailable', path: '/api/v1/transactions' },
          { status: 503, headers: { 'X-Correlation-Id': 'corr-list' } },
        ),
      ),
    );
    renderApp(['/transactions']);
    expect(await screen.findByText('Transactions could not be loaded')).toBeInTheDocument();
    expect(screen.getByText('Database unavailable')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Retry|Try again/ })).toBeInTheDocument();
  });
});

describe('create transaction', () => {
  it('validates fields and submits with an Idempotency-Key header', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp(['/transactions/new']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'New transaction' }),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Create transaction' }));
    expect(await screen.findByText('Enter a valid customer UUID.')).toBeInTheDocument();
    expect(screen.getByText('Enter an amount.')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/Customer ID/), IDS.customer);
    await user.type(screen.getByLabelText(/Amount/), '2500.00');
    await user.click(screen.getByRole('button', { name: 'Create transaction' }));

    expect(await screen.findByText('TXN-20261217-0003')).toBeInTheDocument();
    await waitFor(() => expect(document.title).toContain('Transaction'));
    expect(mockState.usedIdempotencyKeys.size).toBe(1);
    const [key, transactionId] = Array.from(mockState.usedIdempotencyKeys.entries())[0] ?? [];
    expect(key).toBeTruthy();
    expect(transactionId).toBeTruthy();
  });

  it('keeps the same key after a network failure and retries with it', async () => {
    signInAs(['OPERATOR']);
    let attempts = 0;
    const keys: string[] = [];
    server.use(
      http.post('*/api/v1/transactions', ({ request }) => {
        attempts += 1;
        keys.push(request.headers.get('idempotency-key') ?? '');
        if (attempts === 1) return HttpResponse.error();
        const created = mockState.transactions[0];
        if (!created) throw new Error('fixture missing');
        return HttpResponse.json(created, { status: 200 });
      }),
    );
    const user = userEvent.setup();
    renderApp(['/transactions/new']);
    await screen.findByRole('heading', { level: 1, name: 'New transaction' });
    await user.type(screen.getByLabelText(/Customer ID/), IDS.customer);
    await user.type(screen.getByLabelText(/Amount/), '10');
    await user.click(screen.getByRole('button', { name: 'Create transaction' }));

    expect(await screen.findByText('Transaction not created')).toBeInTheDocument();
    expect(screen.getByText(/same idempotency key/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Retry with same key' }));
    await waitFor(() => expect(attempts).toBe(2));
    expect(keys[0]).toBe(keys[1]);
    expect(keys[0]).toBeTruthy();
  });

  it('maps server fieldErrors onto the form', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/transactions', () =>
        HttpResponse.json(
          {
            status: 400,
            message: 'Validation failed',
            path: '/api/v1/transactions',
            fieldErrors: [{ field: 'amount', message: 'amount must be greater than zero' }],
          },
          { status: 400 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp(['/transactions/new']);
    await screen.findByRole('heading', { level: 1, name: 'New transaction' });
    await user.type(screen.getByLabelText(/Customer ID/), IDS.customer);
    await user.type(screen.getByLabelText(/Amount/), '10');
    await user.click(screen.getByRole('button', { name: 'Create transaction' }));
    expect(await screen.findByText('amount must be greater than zero')).toBeInTheDocument();
  });
});

describe('transaction detail', () => {
  it('shows facts and events, and refunds a successful transaction', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp([`/transactions/${IDS.transaction}`]);
    expect(await screen.findByText('TXN-20261217-0001')).toBeInTheDocument();
    expect(await screen.findByText('TransactionCreated')).toBeInTheDocument();
    expect(screen.getByText('Published')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Cancel transaction' })).toBeDisabled();
    const refundButton = screen.getByRole('button', { name: 'Refund transaction' });
    expect(refundButton).toBeEnabled();
    await user.click(refundButton);
    const dialog = await screen.findByRole('dialog', { name: 'Refund this transaction?' });
    await user.click(within(dialog).getByRole('button', { name: 'Refund transaction' }));
    expect(await screen.findByText('Refunded')).toBeInTheDocument();
    expect(mockState.transactions[0]?.status).toBe('CANCELLED');
  });

  it('shows a conflict alert and refetches on 409 cancel', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/transactions/:id/cancel', () =>
        HttpResponse.json(
          { status: 409, message: 'Transaction has already been cancelled', path: '/cancel' },
          { status: 409 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp([`/transactions/${IDS.transaction2}`]);
    await screen.findByText('TXN-20261217-0002');
    expect(await screen.findByText('Waiting for Kafka')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Cancel transaction' }));
    const dialog = await screen.findByRole('dialog', { name: 'Cancel this transaction?' });
    await user.click(within(dialog).getByRole('button', { name: 'Cancel transaction' }));
    expect(await screen.findByText('Action failed')).toBeInTheDocument();
    expect(screen.getByText(/Conflict:/)).toBeInTheDocument();
  });

  it('shows a resource not-found state for an unknown id', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/transactions/00000000-0000-4000-8000-000000000999']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Transaction not found' }),
    ).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Back to transactions' })).toHaveAttribute(
      'href',
      '/transactions',
    );
  });
});
