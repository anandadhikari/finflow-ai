import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

test.describe('mocked journeys: admin operations', () => {
  test.beforeEach(async ({ page }) => {
    await signInAs(page, ['ADMIN'], '/admin/operations');
    await expect(page.getByRole('heading', { level: 1, name: 'Admin operations' })).toBeVisible();
  });

  test('requeues outbox events for the chosen owner after confirmation', async ({ page }) => {
    await page.getByLabel(/Event IDs/).fill(`${E2E_IDS.event}\n${E2E_IDS.result}`);
    await page.getByLabel('Outbox owner').selectOption('payments');
    await page.getByRole('button', { name: 'Requeue outbox events' }).click();
    const dialog = page.getByRole('dialog', { name: 'Requeue outbox events?' });
    await dialog.getByRole('button', { name: 'Requeue outbox events' }).click();
    await expect(page.getByText('Requeue completed (audited)')).toBeVisible();
    await expect(page.getByText('Requested')).toBeVisible();
    await expect(page.getByText('Requeued').first()).toBeVisible();
  });

  test('replays dead letters for all four consumer mappings', async ({ page }) => {
    await page.getByRole('tab', { name: 'Dead-letter replay' }).click();
    const consumer = page.getByLabel('Consumer mapping');
    const consumers = [
      'payment-service',
      'transaction-service',
      'reconciliation-service',
      'notification-service',
    ];
    for (const value of consumers) {
      await consumer.selectOption(value);
      await page.getByRole('button', { name: 'Replay records' }).click();
      const dialog = page.getByRole('dialog', { name: 'Replay dead-letter records?' });
      await dialog.getByRole('button', { name: 'Replay records' }).click();
      await expect(page.getByText('Replay completed (audited)')).toBeVisible();
      await expect(page.getByText('Replayed')).toBeVisible();
    }
  });

  test('rebuilds the reconciliation projection and shows the result', async ({ page }) => {
    await page.getByRole('tab', { name: 'Projection rebuild' }).click();
    await page.getByRole('button', { name: 'Rebuild projection' }).click();
    const dialog = page.getByRole('dialog', {
      name: 'Rebuild the reconciliation projection?',
    });
    await dialog.getByRole('button', { name: 'Rebuild projection' }).click();
    await expect(page.getByText('Projection rebuild completed (audited)')).toBeVisible();
    await expect(page.getByText('Events applied')).toBeVisible();
  });

  test('rejects invalid requeue ids before calling the API', async ({ page }) => {
    await page.getByLabel(/Event IDs/).fill('not-a-uuid');
    await page.getByRole('button', { name: 'Requeue outbox events' }).click();
    await expect(page.getByText(/Invalid UUID values/)).toBeVisible();
    await expect(page.getByRole('dialog')).toHaveCount(0);
  });
});
