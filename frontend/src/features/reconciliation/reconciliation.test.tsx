import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS, mockState } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('settlement upload', () => {
  it('uploads a CSV, shows the batch and runs reconciliation', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { container } = renderApp(['/reconciliation/settlements']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Settlements' }),
    ).toBeInTheDocument();

    const fileInput = container.querySelector<HTMLInputElement>('input[type="file"]');
    if (!fileInput) throw new Error('file input missing');
    await user.upload(
      fileInput,
      new File(['ext,txn,amount,currency,status\n'], 'settlement.csv', { type: 'text/csv' }),
    );
    await user.type(screen.getByLabelText(/Source/), 'GATEWAY_CSV');
    fireEvent.change(screen.getByLabelText(/Business date/), { target: { value: '2026-12-17' } });
    await user.click(screen.getByRole('button', { name: 'Upload settlement' }));

    expect((await screen.findAllByText('Settlement uploaded')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('BATCH-20261217-0001')).length).toBeGreaterThan(0);
    expect(window.localStorage.getItem('finflow:recent-batches')).toContain(IDS.batch);

    await user.click(screen.getByRole('button', { name: 'Run reconciliation' }));
    expect(await screen.findByText('Run summary')).toBeInTheDocument();
    expect(mockState.batch.status).toBe('COMPLETED');
    expect(screen.getByText(/exceptions created 2/)).toBeInTheDocument();
  });

  it('shows the duplicate-file notice for a 200 upload response', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/settlements/upload', () =>
        HttpResponse.json(mockState.batch, { status: 200 }),
      ),
    );
    const user = userEvent.setup();
    const { container } = renderApp(['/reconciliation/settlements']);
    await screen.findByRole('heading', { level: 1, name: 'Settlements' });
    const fileInput = container.querySelector<HTMLInputElement>('input[type="file"]');
    if (!fileInput) throw new Error('file input missing');
    await user.upload(fileInput, new File(['x'], 'settlement.csv', { type: 'text/csv' }));
    await user.type(screen.getByLabelText(/Source/), 'GATEWAY_CSV');
    fireEvent.change(screen.getByLabelText(/Business date/), { target: { value: '2026-12-17' } });
    await user.click(screen.getByRole('button', { name: 'Upload settlement' }));
    expect(await screen.findByText('Existing batch returned')).toBeInTheDocument();
    expect(
      screen.getByText(/Identical file already uploaded for this source and date/),
    ).toBeInTheDocument();
  });

  it('shows the server CSV line-number message on 400', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/settlements/upload', () =>
        HttpResponse.json(
          {
            status: 400,
            message: 'Row 3: amount is not valid',
            path: '/api/v1/settlements/upload',
          },
          { status: 400 },
        ),
      ),
    );
    const user = userEvent.setup();
    const { container } = renderApp(['/reconciliation/settlements']);
    await screen.findByRole('heading', { level: 1, name: 'Settlements' });
    const fileInput = container.querySelector<HTMLInputElement>('input[type="file"]');
    if (!fileInput) throw new Error('file input missing');
    await user.upload(fileInput, new File(['x'], 'settlement.csv', { type: 'text/csv' }));
    await user.type(screen.getByLabelText(/Source/), 'GATEWAY_CSV');
    fireEvent.change(screen.getByLabelText(/Business date/), { target: { value: '2026-12-17' } });
    await user.click(screen.getByRole('button', { name: 'Upload settlement' }));
    expect(await screen.findByText('Row 3: amount is not valid')).toBeInTheDocument();
  });
});

describe('batch results', () => {
  it('runs a RECEIVED batch, shows results and filters by match status', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { router } = renderApp([`/reconciliation/batches/${IDS.batch}`]);
    expect(await screen.findByText('BATCH-20261217-0001')).toBeInTheDocument();
    expect((await screen.findAllByText('Received')).length).toBeGreaterThan(0);
    expect(screen.getByText('TXN-20261217-0001')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /View exceptions for this batch/ })).toHaveAttribute(
      'href',
      `/reconciliation/exceptions?batchId=${IDS.batch}`,
    );

    await user.click(screen.getByRole('button', { name: 'Run reconciliation' }));
    const dialog = await screen.findByRole('dialog', {
      name: 'Run reconciliation for this batch?',
    });
    await user.click(within(dialog).getByRole('button', { name: 'Run reconciliation' }));
    expect(await screen.findByText('Reconciliation summary')).toBeInTheDocument();
    expect(mockState.batch.status).toBe('COMPLETED');

    await user.selectOptions(screen.getByLabelText(/Filter match status/), 'AMOUNT_MISMATCH');
    await waitFor(() =>
      expect(router.state.location.search).toContain('matchStatus=AMOUNT_MISMATCH'),
    );
    expect(await screen.findByText('TXN-20261217-0001')).toBeInTheDocument();
  });

  it('shows a resource not-found state for an unknown batch', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/reconciliation/batches/00000000-0000-4000-8000-000000000999']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Batch not found' }),
    ).toBeInTheDocument();
  });
});

describe('exceptions queue', () => {
  it('renders the insights strip, filters rows from the URL and updates the URL', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { router } = renderApp(['/reconciliation/exceptions?status=OPEN&severity=HIGH']);
    expect(await screen.findByText('Open total')).toBeInTheDocument();
    expect(await screen.findByText('TXN-20261217-0001')).toBeInTheDocument();
    expect(screen.queryByText('TXN-20261217-0002')).not.toBeInTheDocument();

    await user.type(screen.getByLabelText(/Category/), 'amount_mismatch');
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    await waitFor(() => expect(router.state.location.search).toContain('category=AMOUNT_MISMATCH'));
    expect(router.state.location.search).toContain('status=OPEN');
  });

  it('validates a malformed batch id filter', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp(['/reconciliation/exceptions']);
    await screen.findByRole('heading', { level: 1, name: 'Exceptions' });
    await user.type(screen.getByLabelText(/Batch ID/), 'bad');
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    expect(await screen.findByText('Batch ID must be a valid UUID.')).toBeInTheDocument();
  });
});

describe('exception detail', () => {
  it('assigns, resolves and reopens an exception', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    expect(await screen.findByText('Verified facts')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Assign' }));
    const assignDialog = await screen.findByRole('dialog', { name: 'Assign exception' });
    await user.type(within(assignDialog).getByLabelText(/Assigned to/), 'operator-2');
    await user.click(within(assignDialog).getByRole('button', { name: 'Assign exception' }));
    await waitFor(() => expect(screen.getByText('operator-2')).toBeInTheDocument());

    await user.click(screen.getByRole('button', { name: 'Resolve exception' }));
    const resolveDialog = await screen.findByRole('dialog', { name: 'Resolve exception' });
    await user.click(within(resolveDialog).getByRole('button', { name: 'Resolve exception' }));
    expect(await screen.findByText('Enter a note for the audit record.')).toBeInTheDocument();
    await user.type(within(resolveDialog).getByLabelText(/Resolution notes/), 'Matched manually');
    await user.click(within(resolveDialog).getByRole('button', { name: 'Resolve exception' }));
    await waitFor(() => expect(screen.getByText('Resolved')).toBeInTheDocument());
    expect(screen.getByText('Matched manually')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Reopen exception' }));
    const reopenDialog = await screen.findByRole('dialog', { name: 'Reopen exception' });
    await user.type(within(reopenDialog).getByLabelText(/Reopen reason/), 'Wrong resolution');
    await user.click(within(reopenDialog).getByRole('button', { name: 'Reopen exception' }));
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Resolve exception' })).toBeInTheDocument(),
    );
  });

  it('shows a conflict alert when the exception changed (409)', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.patch('*/api/v1/reconciliation/exceptions/:id', () =>
        HttpResponse.json(
          { status: 409, message: 'Exception is already resolved', path: '/api/v1/exceptions' },
          { status: 409 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    await screen.findByText('Verified facts');
    await user.click(screen.getByRole('button', { name: 'Resolve exception' }));
    const dialog = await screen.findByRole('dialog', { name: 'Resolve exception' });
    await user.type(within(dialog).getByLabelText(/Resolution notes/), 'Notes');
    await user.click(within(dialog).getByRole('button', { name: 'Resolve exception' }));
    expect(await screen.findByText('Action failed')).toBeInTheDocument();
    expect(screen.getByText(/already in another state/)).toBeInTheDocument();
  });

  it('shows not-found for an unknown exception id', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/reconciliation/exceptions/00000000-0000-4000-8000-000000000999']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Exception not found' }),
    ).toBeInTheDocument();
  });
});

describe('insights page', () => {
  it('loads insights and changes the window from the URL selector', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { router } = renderApp(['/reconciliation/insights']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Reconciliation insights' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('Open total')).toBeInTheDocument();
    expect(screen.getByText('Open exceptions by severity')).toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Insights window'), '30');
    await waitFor(() => expect(router.state.location.search).toContain('days=30'));
  });

  it('shows an error state when insights fail', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.get('*/api/v1/reconciliation/exceptions/insights', () =>
        HttpResponse.json({ status: 500, message: 'Insights failed' }, { status: 500 }),
      ),
    );
    renderApp(['/reconciliation/insights']);
    expect(await screen.findByText('Insights could not be loaded')).toBeInTheDocument();
  });
});
