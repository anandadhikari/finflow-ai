import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

const WIDTHS = [375, 768, 1024, 1280];

const ROUTES: { label: string; path: string; heading: string }[] = [
  { label: 'dashboard', path: '/dashboard', heading: 'Operations overview' },
  { label: 'transactions list', path: '/transactions', heading: 'Transactions' },
  { label: 'transaction create', path: '/transactions/new', heading: 'New transaction' },
  {
    label: 'transaction detail',
    path: `/transactions/${E2E_IDS.transaction}`,
    heading: 'TXN-20261217-0001',
  },
  { label: 'payment lookup', path: '/payments', heading: 'Payments' },
  { label: 'payment detail', path: `/payments/${E2E_IDS.payment}`, heading: /Payment/ },
  { label: 'settlements', path: '/reconciliation/settlements', heading: 'Settlements' },
  {
    label: 'batch results',
    path: `/reconciliation/batches/${E2E_IDS.batch}`,
    heading: 'BATCH-20261217-0001',
  },
  { label: 'exceptions queue', path: '/reconciliation/exceptions', heading: 'Exceptions' },
  {
    label: 'exception detail',
    path: `/reconciliation/exceptions/${E2E_IDS.exception}`,
    heading: 'Exception',
  },
  { label: 'insights', path: '/reconciliation/insights', heading: 'Reconciliation insights' },
  { label: 'ai assistant', path: '/ai', heading: 'AI Assistant' },
  { label: 'knowledge', path: '/ai/knowledge', heading: 'Knowledge' },
  { label: 'notifications', path: '/notifications', heading: 'Notifications' },
  {
    label: 'notification detail',
    path: `/notifications/${E2E_IDS.notification}`,
    heading: /Notification/,
  },
];

test('responsive: no horizontal page scroll at 375, 768, 1024 and 1280 px', async ({ page }) => {
  test.setTimeout(240_000);
  const overflows: { width: number; label: string; scrollWidth: number; offenders: string[] }[] =
    [];
  await signInAs(page, ['OPERATOR']);

  for (const width of WIDTHS) {
    await page.setViewportSize({ width, height: 900 });
    for (const route of ROUTES) {
      await page.goto(route.path);
      await expect(page.getByRole('heading', { level: 1 }).first()).toContainText(route.heading);
      const result = await page.evaluate(() => {
        const doc = document.documentElement;
        const viewport = window.innerWidth;
        const offenders: string[] = [];
        if (doc.scrollWidth > viewport + 1) {
          for (const element of Array.from(document.querySelectorAll<HTMLElement>('body *'))) {
            const rect = element.getBoundingClientRect();
            if (rect.width > 0 && rect.right > viewport + 1) {
              const style = getComputedStyle(element);
              // Content inside a horizontal scroll container is allowed to be wider than the page.
              let parent = element.parentElement;
              let inScroller = false;
              while (parent && parent !== document.body) {
                const overflowX = getComputedStyle(parent).overflowX;
                if (overflowX === 'auto' || overflowX === 'scroll' || overflowX === 'hidden') {
                  inScroller = true;
                  break;
                }
                parent = parent.parentElement;
              }
              if (!inScroller && style.position !== 'fixed') {
                offenders.push(
                  `${element.tagName.toLowerCase()}.${String(element.className).slice(0, 80)} (right ${Math.round(rect.right)})`,
                );
                if (offenders.length >= 5) break;
              }
            }
          }
        }
        return { scrollWidth: doc.scrollWidth, viewport, offenders };
      });
      if (result.scrollWidth > result.viewport + 1) {
        overflows.push({ width, label: route.label, ...result });
      }
    }
  }

  expect(overflows, `Horizontal overflow:\n${JSON.stringify(overflows, null, 2)}`).toEqual([]);
});

test('responsive: mobile navigation drawer opens, navigates and closes at 375 px', async ({
  page,
}) => {
  await page.setViewportSize({ width: 375, height: 812 });
  await signInAs(page, ['OPERATOR']);

  await page.getByRole('button', { name: 'Open navigation' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog).toBeVisible();
  await dialog.getByRole('link', { name: 'Transactions', exact: true }).click();
  await expect(page).toHaveURL(/\/transactions$/);
  await expect(page.getByRole('heading', { level: 1, name: 'Transactions' })).toBeVisible();
  await expect(dialog).toBeHidden();

  // Tables stay inside their own scroll region, not the page.
  const tableRegion = page.getByRole('region', { name: 'Transactions table' });
  await expect(tableRegion).toBeVisible();
  const pageOverflow = await page.evaluate(
    () => document.documentElement.scrollWidth - window.innerWidth,
  );
  expect(pageOverflow).toBeLessThanOrEqual(1);
});

test('responsive: admin operations tabs fit at 375 px', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 812 });
  await signInAs(page, ['ADMIN'], '/admin/operations');
  await expect(page.getByRole('heading', { level: 1, name: 'Admin operations' })).toBeVisible();
  for (const tab of ['Dead-letter replay', 'Projection rebuild', 'Outbox requeue']) {
    await page.getByRole('tab', { name: tab }).click();
    const overflow = await page.evaluate(
      () => document.documentElement.scrollWidth - window.innerWidth,
    );
    expect(overflow, `overflow on ${tab}`).toBeLessThanOrEqual(1);
  }
});
