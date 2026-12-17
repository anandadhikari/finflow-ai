import { describe, expect, it } from 'vitest';

import { getBreadcrumbs, getVisibleNavigation } from '@/lib/constants/navigation';

describe('getVisibleNavigation', () => {
  it('hides admin operations from operators', () => {
    const labels = getVisibleNavigation(['OPERATOR']).flatMap((group) =>
      group.items.map((item) => item.label),
    );
    expect(labels).toContain('Transactions');
    expect(labels).toContain('Exceptions');
    expect(labels).toContain('Insights');
    expect(labels).not.toContain('Admin operations');
  });

  it('shows admin operations to admins', () => {
    const labels = getVisibleNavigation(['ADMIN']).flatMap((group) =>
      group.items.map((item) => item.label),
    );
    expect(labels).toContain('Admin operations');
    expect(labels).toContain('Dashboard');
  });

  it('returns no groups when the user has no known role', () => {
    expect(getVisibleNavigation(['SERVICE'])).toEqual([]);
  });
});

describe('getBreadcrumbs', () => {
  it('returns only Dashboard for the dashboard route', () => {
    expect(getBreadcrumbs('/dashboard')).toEqual([{ label: 'Dashboard', to: undefined }]);
  });

  it('returns Dashboard plus the known page label', () => {
    expect(getBreadcrumbs('/transactions')).toEqual([
      { label: 'Dashboard', to: '/dashboard' },
      { label: 'Transactions', to: undefined },
    ]);
    expect(getBreadcrumbs('/transactions/new')).toEqual([
      { label: 'Dashboard', to: '/dashboard' },
      { label: 'New transaction', to: undefined },
    ]);
  });

  it('builds detail trails from path prefixes', () => {
    expect(getBreadcrumbs('/payments/abc')).toEqual([
      { label: 'Dashboard', to: '/dashboard' },
      { label: 'Payments', to: '/payments' },
      { label: 'Details', to: undefined },
    ]);
    expect(getBreadcrumbs('/reconciliation/batches/abc')).toEqual([
      { label: 'Dashboard', to: '/dashboard' },
      { label: 'Settlements', to: '/reconciliation/settlements' },
      { label: 'Batch results', to: undefined },
    ]);
  });

  it('falls back to a generic page label for unknown paths', () => {
    expect(getBreadcrumbs('/unknown/path')).toEqual([
      { label: 'Dashboard', to: '/dashboard' },
      { label: 'Page', to: undefined },
    ]);
  });
});
