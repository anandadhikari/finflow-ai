import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import { ChartContainer } from '@/components/common/ChartContainer';
import { CopyButton } from '@/components/common/CopyButton';
import { DateTime } from '@/components/common/DateTime';
import { EmptyState } from '@/components/common/EmptyState';
import { ErrorState } from '@/components/common/ErrorState';
import { FilterBar } from '@/components/common/FilterBar';
import { ForbiddenState } from '@/components/common/ForbiddenState';
import { JsonViewer } from '@/components/common/JsonViewer';
import { LoadingState } from '@/components/common/LoadingState';
import { Money } from '@/components/common/Money';
import { PageHeader } from '@/components/common/PageHeader';
import { SectionCard } from '@/components/common/SectionCard';
import { StatusBadge } from '@/components/common/StatusBadge';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';

describe('layout helpers', () => {
  it('renders PageHeader as the page h1 with description, breadcrumb and actions', () => {
    render(
      <PageHeader
        title="Transactions"
        description="Track payment transactions."
        breadcrumb={<span>Breadcrumb slot</span>}
        actions={<Button>New transaction</Button>}
      />,
    );
    const heading = screen.getByRole('heading', { level: 1, name: 'Transactions' });
    expect(heading).toBeInTheDocument();
    expect(screen.getByText('Track payment transactions.')).toBeInTheDocument();
    expect(screen.getByText('Breadcrumb slot')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'New transaction' })).toBeInTheDocument();
  });

  it('renders SectionCard title as h2 with content and actions', () => {
    render(
      <SectionCard title="Summary" description="Details" actions={<Button>Refresh</Button>}>
        <p>Body content</p>
      </SectionCard>,
    );
    expect(screen.getByRole('heading', { level: 2, name: 'Summary' })).toBeInTheDocument();
    expect(screen.getByText('Details')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Refresh' })).toBeInTheDocument();
    expect(screen.getByText('Body content')).toBeInTheDocument();
  });
});

describe('data states', () => {
  it('shows a busy loading status with hidden label', () => {
    const { container } = render(<LoadingState label="Loading transactions…" rows={2} />);
    const status = screen.getByRole('status');
    expect(status).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByText('Loading transactions…')).toHaveClass('sr-only');
    expect(container.querySelectorAll('.animate-pulse')).toHaveLength(2);
  });

  it('shows an empty state with title, explanation and action', () => {
    render(
      <EmptyState
        title="No transactions yet"
        description="Create the first transaction."
        action={<Button>New transaction</Button>}
      />,
    );
    expect(
      screen.getByRole('heading', { level: 2, name: 'No transactions yet' }),
    ).toBeInTheDocument();
    expect(screen.getByText('Create the first transaction.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'New transaction' })).toBeInTheDocument();
  });

  it('shows error details, correlation id and a working retry action', async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    render(
      <ErrorState
        title="Could not load transactions"
        message="Gateway timeout."
        correlationId="corr-123"
        onRetry={onRetry}
      />,
    );
    expect(screen.getByRole('alert')).toHaveTextContent('Could not load transactions');
    expect(screen.getByText('Gateway timeout.')).toBeInTheDocument();
    expect(screen.getByText('corr-123')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Copy correlation ID' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Try again' }));
    expect(onRetry).toHaveBeenCalledTimes(1);
  });

  it('renders ForbiddenState with defaults and an action', () => {
    render(<ForbiddenState action={<Button>Back</Button>} />);
    expect(screen.getByRole('heading', { name: 'You do not have access' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Back' })).toBeInTheDocument();
  });
});

describe('data display components', () => {
  it('renders StatusBadge with an icon and text, not colour alone', () => {
    const { container } = render(<StatusBadge tone="danger">Failed</StatusBadge>);
    expect(screen.getByText('Failed')).toBeInTheDocument();
    const icon = container.querySelector('svg');
    expect(icon).not.toBeNull();
    expect(icon).toHaveAttribute('aria-hidden', 'true');
  });

  it('formats Money without arithmetic and handles null', () => {
    const { rerender } = render(<Money value="2500.00" currency="INR" locale="en-IN" />);
    const text = screen.getByText(/2,500\.00/);
    expect(text.textContent?.replace(/\s+/g, ' ')).toBe('INR 2,500.00');
    expect(text).toHaveAttribute('title', '2500.00 INR');
    expect(text).toHaveClass('tabular-nums');

    rerender(<Money value={null} currency="INR" />);
    expect(screen.getByText('—')).toBeInTheDocument();
  });

  it('renders DateTime with an ISO datetime attribute and UTC tooltip', () => {
    const { rerender } = render(
      <DateTime value="2026-12-17T10:30:00.000Z" locale="en-GB" timeZone="UTC" />,
    );
    const time = screen.getByText(/10:30/);
    expect(time.tagName).toBe('TIME');
    expect(time).toHaveAttribute('dateTime', '2026-12-17T10:30:00.000Z');
    expect(time).toHaveAttribute('title', '2026-12-17T10:30:00.000Z (UTC)');

    rerender(<DateTime value={null} />);
    expect(screen.getByText('—')).toBeInTheDocument();
  });

  it('renders JsonViewer as escaped text and never creates markup from data', () => {
    const payload = { note: '<script>alert(1)</script>', count: 2 };
    const { container } = render(<JsonViewer data={payload} defaultOpen summary="Raw payload" />);
    expect(screen.getByText('Raw payload')).toBeInTheDocument();
    const pre = container.querySelector('pre');
    expect(pre?.textContent).toContain('<script>alert(1)</script>');
    expect(container.querySelector('script')).toBeNull();
    expect(screen.getByRole('button', { name: 'Copy JSON' })).toBeInTheDocument();
  });

  it('copies text and announces success', async () => {
    const user = userEvent.setup();
    render(<CopyButton value="copy-me" label="Copy reference" />);
    await user.click(screen.getByRole('button', { name: 'Copy reference' }));
    expect(await navigator.clipboard.readText()).toBe('copy-me');
    await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('Copied'));
  });
});

describe('ChartContainer and FilterBar', () => {
  it('shows an empty state without rendering the chart', () => {
    render(
      <ChartContainer title="Severity mix" empty emptyMessage="No exceptions in this window.">
        <p>Chart canvas</p>
      </ChartContainer>,
    );
    expect(screen.getByRole('heading', { name: 'Severity mix' })).toBeInTheDocument();
    expect(screen.getByText('No exceptions in this window.')).toBeInTheDocument();
    expect(screen.queryByText('Chart canvas')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Show table' })).not.toBeInTheDocument();
  });

  it('toggles between the chart and its accessible table alternative', async () => {
    const user = userEvent.setup();
    render(
      <ChartContainer
        title="Severity mix"
        description="Counts by severity."
        table={
          <table>
            <caption>Severity table</caption>
            <tbody>
              <tr>
                <td>High</td>
              </tr>
            </tbody>
          </table>
        }
      >
        <p>Chart canvas</p>
      </ChartContainer>,
    );
    expect(screen.getByRole('img', { name: 'Severity mix' })).toHaveTextContent('Chart canvas');
    await user.click(screen.getByRole('button', { name: 'Show table' }));
    expect(screen.getByRole('table', { name: 'Severity table' })).toBeInTheDocument();
    expect(screen.queryByRole('img', { name: 'Severity mix' })).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Show chart' }));
    expect(screen.getByRole('img', { name: 'Severity mix' })).toBeInTheDocument();
  });

  it('submits and clears filters through callbacks', async () => {
    const user = userEvent.setup();
    const onApply = vi.fn();
    const onClear = vi.fn();
    render(
      <FilterBar onApply={onApply} onClear={onClear}>
        <Input aria-label="Status" placeholder="OPEN" />
      </FilterBar>,
    );
    await user.click(screen.getByRole('button', { name: 'Apply' }));
    await user.click(screen.getByRole('button', { name: 'Clear' }));
    expect(onApply).toHaveBeenCalledTimes(1);
    expect(onClear).toHaveBeenCalledTimes(1);
  });
});
