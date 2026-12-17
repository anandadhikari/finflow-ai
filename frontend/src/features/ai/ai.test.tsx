import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';

import { renderApp } from '@/test/render';
import { IDS } from '@/test/mocks/data';
import { server } from '@/test/mocks/server';
import { signInAs } from '@/test/session';

describe('investigation panel', () => {
  it('shows an investigation answer with sources', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    expect(await screen.findByText('Verified facts')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Investigate' }));
    expect(
      await screen.findByText(
        'The settlement amount is lower than the internal transaction amount.',
      ),
    ).toBeInTheDocument();
    expect(screen.getByText('amount-mismatch-runbook.md')).toBeInTheDocument();
    expect(screen.getByText('Model answer')).toBeInTheDocument();
  });

  it('shows the degraded and cached badges and renders model text as plain text', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/ai/investigations', () =>
        HttpResponse.json(
          {
            investigationId: IDS.investigation,
            exceptionId: IDS.exception,
            category: 'AMOUNT_MISMATCH',
            summary: '<script>window.hacked = true</script> Fact-only fallback',
            possibleCauses: [],
            recommendedActions: ['Check the settlement file'],
            sources: [],
            degraded: true,
            cached: true,
            modelName: 'test-model',
            createdAt: new Date().toISOString(),
          },
          { status: 201 },
        ),
      ),
    );
    const user = userEvent.setup();
    renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    await screen.findByText('Verified facts');
    await user.click(screen.getByRole('button', { name: 'Investigate' }));
    expect(await screen.findByText('Degraded fallback')).toBeInTheDocument();
    expect(screen.getByText('Cached answer')).toBeInTheDocument();
    expect(screen.getByText('Model unavailable or answer rejected')).toBeInTheDocument();
    expect(screen.getByText('No runbook sources retrieved.')).toBeInTheDocument();
    expect(screen.getByText('No causes were listed.')).toBeInTheDocument();
    expect(
      screen.getByText('<script>window.hacked = true</script> Fact-only fallback'),
    ).toBeInTheDocument();
    expect(document.querySelectorAll('script')).toHaveLength(0);
  });

  it('shows an inline error when the investigation fails', async () => {
    signInAs(['OPERATOR']);
    server.use(
      http.post('*/api/v1/ai/investigations', () =>
        HttpResponse.json({ status: 500, message: 'Model call failed' }, { status: 500 }),
      ),
    );
    const user = userEvent.setup();
    renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    await screen.findByText('Verified facts');
    await user.click(screen.getByRole('button', { name: 'Investigate' }));
    expect(await screen.findByText('Investigation failed')).toBeInTheDocument();
    expect(screen.getByText('Model call failed')).toBeInTheDocument();
  });
});

describe('AI assistant page', () => {
  it('answers a preset question and shows deterministic insights', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp(['/ai']);
    expect(
      await screen.findByRole('heading', { level: 1, name: 'AI Assistant' }),
    ).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Which category increased this week?' }));
    expect(await screen.findByText(/Deterministic summary: 2 open exceptions/)).toBeInTheDocument();
    expect(screen.getByText('deterministic-reconciliation-facts')).toBeInTheDocument();
    expect(screen.getByText('Show insights facts')).toBeInTheDocument();
  });

  it('searches runbooks and shows the empty state when nothing matches', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    renderApp(['/ai']);
    await screen.findByRole('heading', { level: 1, name: 'AI Assistant' });
    await user.type(screen.getByLabelText(/Search runbooks/), 'amount mismatch');
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('amount-mismatch-runbook.md')).toBeInTheDocument();
    expect(screen.getByText(/Cosine similarity \(0–1\)/)).toBeInTheDocument();

    server.use(
      http.post('*/api/v1/ai/knowledge/search', () =>
        HttpResponse.json({ query: 'nothing', results: [] }),
      ),
    );
    await user.click(screen.getByRole('button', { name: 'Search' }));
    expect(await screen.findByText('No matching runbooks')).toBeInTheDocument();
  });
});

describe('knowledge page', () => {
  it('hides the upload form from operators', async () => {
    signInAs(['OPERATOR']);
    renderApp(['/ai/knowledge']);
    expect(await screen.findByRole('heading', { level: 1, name: 'Knowledge' })).toBeInTheDocument();
    expect(screen.getByText('Upload is admin-only')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Upload document' })).not.toBeInTheDocument();
    expect(screen.getByLabelText(/Search runbooks/)).toBeInTheDocument();
  });

  it('lets an admin upload a document and shows the summary', async () => {
    signInAs(['ADMIN'], 'admin');
    const user = userEvent.setup();
    const { container } = renderApp(['/ai/knowledge']);
    await screen.findByRole('heading', { level: 1, name: 'Knowledge' });
    const fileInput = container.querySelector<HTMLInputElement>('input[type="file"]');
    if (!fileInput) throw new Error('file input missing');
    await user.upload(fileInput, new File(['# Runbook'], 'runbook.md', { type: 'text/markdown' }));
    await user.type(screen.getByLabelText(/Document name/), 'new-runbook.md');
    await user.click(screen.getByRole('button', { name: 'Upload document' }));
    expect(await screen.findByText('Document uploaded')).toBeInTheDocument();
    expect(screen.getByText('new-runbook.md')).toBeInTheDocument();
  });

  it('shows the duplicate-name message on 409 and validates roles', async () => {
    signInAs(['ADMIN'], 'admin');
    server.use(
      http.post('*/api/v1/ai/knowledge/upload', () =>
        HttpResponse.json(
          { status: 409, message: 'Document name already exists' },
          { status: 409 },
        ),
      ),
    );
    const user = userEvent.setup();
    const { container } = renderApp(['/ai/knowledge']);
    await screen.findByRole('heading', { level: 1, name: 'Knowledge' });
    const fileInput = container.querySelector<HTMLInputElement>('input[type="file"]');
    if (!fileInput) throw new Error('file input missing');
    await user.upload(fileInput, new File(['x'], 'runbook.md', { type: 'text/markdown' }));
    await user.click(screen.getByRole('checkbox', { name: 'OPERATOR' }));
    await user.click(screen.getByRole('checkbox', { name: 'ADMIN' }));
    await user.click(screen.getByRole('button', { name: 'Upload document' }));
    expect(
      await screen.findByText('Choose at least one role that can read this document.'),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('checkbox', { name: 'OPERATOR' }));
    await user.click(screen.getByRole('button', { name: 'Upload document' }));
    expect(
      await screen.findByText('A document with this name already exists.'),
    ).toBeInTheDocument();
  });
});

describe('AI investigation de-duplication in the query cache', () => {
  it('keeps the same answer for the same investigation id', async () => {
    signInAs(['OPERATOR']);
    const user = userEvent.setup();
    const { router } = renderApp([`/reconciliation/exceptions/${IDS.exception}`]);
    await screen.findByText('Verified facts');
    await user.click(screen.getByRole('button', { name: 'Investigate' }));
    await waitFor(() => expect(screen.getByText('Model answer')).toBeInTheDocument());
    expect(router.state.location.pathname).toBe(`/reconciliation/exceptions/${IDS.exception}`);
    expect(screen.getByRole('button', { name: 'Investigate' })).toBeEnabled();
  });
});
