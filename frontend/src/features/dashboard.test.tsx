import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('dashboard', () => {
  it('shows KPIs, charts, preview lists and quick actions from real endpoints', async () => {
    signInAs(['OPERATOR']);
    const { router } = renderApp(['/dashboard']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeInTheDocument();
    expect(await screen.findByText('Open exceptions')).toBeInTheDocument();
    expect(await screen.findByText('Failed notifications')).toBeInTheDocument();
    expect(screen.getByText('Transactions (all time)')).toBeInTheDocument();
    expect(await screen.findByText('Open exceptions by severity')).toBeInTheDocument();
    expect(
      screen.getByText('Newly opened by category: this window vs previous'),
    ).toBeInTheDocument();
    expect((await screen.findAllByText('TXN-20261217-0001')).length).toBeGreaterThan(0);
    expect(await screen.findByText('High severity exception opened')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'New transaction' })).toHaveAttribute(
      'href',
      '/transactions/new',
    );
    expect(screen.getByRole('link', { name: 'Upload settlement' })).toHaveAttribute(
      'href',
      '/reconciliation/settlements',
    );
    expect(screen.getByRole('link', { name: 'Ask AI assistant' })).toHaveAttribute('href', '/ai');

    const user = userEvent.setup();
    await user.selectOptions(screen.getByLabelText('Insights window'), '30');
    await waitFor(() => expect(router.state.location.search).toContain('days=30'));
  });

  it('stays usable when the question strip fails', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/ai/questions', () =>
        HttpResponse.json({ status: 503, message: 'AI service unavailable' }, { status: 503 }),
      ),
    );
    const user = userEvent.setup();
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });
    await user.click(screen.getByRole('button', { name: 'Which category increased this week?' }));
    expect(await screen.findByText('Question failed')).toBeInTheDocument();
    expect(screen.getByText('AI service unavailable')).toBeInTheDocument();
    expect(await screen.findByText('Open exceptions')).toBeInTheDocument();
  });

  it('shows per-section errors without breaking the page', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.get('*/api/v1/reconciliation/exceptions/insights', () =>
        HttpResponse.json({ status: 503, message: 'Insights down' }, { status: 503 }),
      ),
      http.get('*/api/v1/notifications', () =>
        HttpResponse.json({ status: 503, message: 'Notifications down' }, { status: 503 }),
      ),
    );
    renderApp(['/dashboard']);
    await screen.findByRole('heading', { level: 1, name: 'Operations overview' });
    expect(await screen.findByText('Exception insights could not be loaded')).toBeInTheDocument();
    expect(await screen.findByText('Notifications unavailable')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'New transaction' })).toBeInTheDocument();
  });
});
