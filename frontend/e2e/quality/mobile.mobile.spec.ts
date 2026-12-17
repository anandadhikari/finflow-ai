import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

test.describe('mobile device journeys (Pixel 7)', () => {
  test('navigates with the drawer, creates a transaction and fits an action dialog', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR']);
    await expect(
      page.getByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeVisible();
    await expect(page.getByRole('navigation', { name: 'Primary' })).toBeHidden();

    await page.getByRole('button', { name: 'Open navigation' }).click();
    const drawer = page.getByRole('dialog');
    await expect(drawer).toBeVisible();
    await drawer.getByRole('link', { name: 'Exceptions', exact: true }).click();
    await expect(page).toHaveURL(/\/reconciliation\/exceptions$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Exceptions' })).toBeVisible();
    await expect(drawer).toBeHidden();

    await page.goto('/transactions/new');
    await page.getByLabel(/Customer ID/).fill(E2E_IDS.customer);
    await page.getByLabel(/Amount/).fill('15.50');
    await page.getByRole('button', { name: 'Create transaction' }).click();
    await expect(page.getByRole('heading', { level: 1 })).toContainText('TXN-20261217-0003');
    expect(
      await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth),
    ).toBeLessThanOrEqual(1);

    await page.goto(`/reconciliation/exceptions/${E2E_IDS.exception}`);
    await page.getByRole('button', { name: 'Assign', exact: true }).click();
    const assignDialog = page.getByRole('dialog', { name: 'Assign exception' });
    await expect(assignDialog).toBeVisible();
    const box = await assignDialog.boundingBox();
    const viewport = page.viewportSize();
    expect(box).not.toBeNull();
    expect(viewport).not.toBeNull();
    if (box && viewport) {
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(viewport.width + 1);
    }
    await assignDialog.getByRole('button', { name: 'Cancel' }).click();
    await expect(assignDialog).toBeHidden();
  });
});
