import AxeBuilder from '@axe-core/playwright';
import { expect, test, type Page } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

interface Finding {
  route: string;
  id: string;
  impact: string | null | undefined;
  help: string;
  nodes: string[];
}

const AXE_TAGS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa'];

async function scan(page: Page, label: string, findings: Finding[]): Promise<void> {
  await page.waitForLoadState('networkidle');
  // Let lazy pages, queries and charts finish painting before the scan.
  await page.waitForTimeout(200);
  const results = await new AxeBuilder({ page }).withTags(AXE_TAGS).analyze();
  for (const violation of results.violations) {
    findings.push({
      route: label,
      id: violation.id,
      impact: violation.impact,
      help: violation.help,
      nodes: violation.nodes.slice(0, 4).map((node) => node.target.join(' ')),
    });
  }
}

test('axe: operator pages have no WCAG A/AA violations', async ({ page }) => {
  test.setTimeout(180_000);
  const findings: Finding[] = [];
  await signInAs(page, ['OPERATOR']);

  const routes: [string, string][] = [
    ['dashboard', '/dashboard'],
    ['transactions list', '/transactions'],
    ['transaction create', '/transactions/new'],
    ['transaction detail', `/transactions/${E2E_IDS.transaction}`],
    ['transaction detail (unpublished event)', `/transactions/${E2E_IDS.transaction2}`],
    ['payment lookup', '/payments'],
    ['payment detail', `/payments/${E2E_IDS.payment}`],
    ['settlements', '/reconciliation/settlements'],
    ['batch results', `/reconciliation/batches/${E2E_IDS.batch}`],
    ['exceptions queue', '/reconciliation/exceptions'],
    ['exception detail', `/reconciliation/exceptions/${E2E_IDS.exception}`],
    ['insights', '/reconciliation/insights'],
    ['ai assistant', '/ai'],
    ['knowledge (operator)', '/ai/knowledge'],
    ['notifications list', '/notifications'],
    ['notification detail', `/notifications/${E2E_IDS.notification}`],
    ['forbidden', '/forbidden'],
    ['not found', '/does-not-exist'],
  ];

  for (const [label, route] of routes) {
    await page.goto(route);
    await page.getByRole('main').waitFor();
    await scan(page, label, findings);
  }

  // Dynamic states: exception investigation answer and filtered notification detail.
  await page.goto(`/reconciliation/exceptions/${E2E_IDS.exception}`);
  await page.getByRole('button', { name: 'Investigate' }).click();
  await expect(page.getByText('Model answer')).toBeVisible();
  await scan(page, 'exception detail with investigation', findings);

  await page.goto('/ai');
  await page.getByRole('button', { name: 'Which category increased this week?' }).click();
  await expect(page.getByText(/Deterministic summary/)).toBeVisible();
  await scan(page, 'ai assistant with answer', findings);

  await page.goto('/notifications?status=FAILED');
  await expect(page.getByText('WEBHOOK').first()).toBeVisible();
  await scan(page, 'notifications filtered (failed)', findings);

  await page.goto(`/notifications/${E2E_IDS.notificationFailed}`);
  await expect(page.getByText('Delivery failure')).toBeVisible();
  await scan(page, 'notification detail (failed)', findings);

  // Dark theme spot checks.
  await page.goto('/dashboard');
  const themeButton = page.getByRole('button', { name: /Theme:/ });
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const isDark = await page.evaluate(() => document.documentElement.classList.contains('dark'));
    if (isDark) break;
    await themeButton.click();
  }
  await scan(page, 'dashboard (dark theme)', findings);
  await page.goto(`/reconciliation/exceptions/${E2E_IDS.exception}`);
  await scan(page, 'exception detail (dark theme)', findings);

  expect(findings, `Axe violations:\n${JSON.stringify(findings, null, 2)}`).toEqual([]);
});

test('axe: admin pages have no WCAG A/AA violations', async ({ page }) => {
  test.setTimeout(120_000);
  const findings: Finding[] = [];
  await signInAs(page, ['ADMIN']);

  await page.goto('/admin/operations');
  await expect(page.getByRole('heading', { level: 1, name: 'Admin operations' })).toBeVisible();
  await scan(page, 'admin operations - outbox', findings);

  await page.getByRole('tab', { name: 'Dead-letter replay' }).click();
  await expect(page.getByLabel('Consumer mapping')).toBeVisible();
  await scan(page, 'admin operations - dead-letter replay', findings);

  await page.getByRole('tab', { name: 'Projection rebuild' }).click();
  await expect(page.getByRole('button', { name: 'Rebuild projection' })).toBeVisible();
  await scan(page, 'admin operations - projection rebuild', findings);

  await page.goto('/ai/knowledge');
  await expect(page.getByText('Upload a knowledge document')).toBeVisible();
  await scan(page, 'knowledge upload (admin)', findings);

  // Mobile navigation drawer state at a narrow width.
  await page.setViewportSize({ width: 375, height: 812 });
  await page.goto('/dashboard');
  await page.getByRole('button', { name: 'Open navigation' }).click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await scan(page, 'mobile navigation drawer', findings);

  expect(findings, `Axe violations:\n${JSON.stringify(findings, null, 2)}`).toEqual([]);
});

test('axe: login page has no WCAG A/AA violations', async ({ page }) => {
  const findings: Finding[] = [];
  await page.goto('/login');
  await expect(
    page.getByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' }),
  ).toBeVisible();
  await scan(page, 'login', findings);
  expect(findings, `Axe violations:\n${JSON.stringify(findings, null, 2)}`).toEqual([]);
});
