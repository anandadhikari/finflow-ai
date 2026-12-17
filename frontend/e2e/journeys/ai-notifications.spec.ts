import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

test.describe('mocked journeys: AI assistant, knowledge and notifications', () => {
  test('asks a preset question, shows the answer and searches runbooks', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/ai');
    await expect(page.getByRole('heading', { level: 1, name: 'AI Assistant' })).toBeVisible();

    await page.getByRole('button', { name: 'Which category increased this week?' }).click();
    await expect(page.getByText(/Deterministic summary: 2 open exceptions/)).toBeVisible();
    await expect(page.getByText('deterministic-reconciliation-facts')).toBeVisible();
    await page.getByText('Show insights facts').click();
    await expect(
      page.getByText('Verified aggregate facts returned with the answer.'),
    ).toBeVisible();

    await page.getByLabel(/Search runbooks/).fill('amount mismatch');
    await page.getByRole('button', { name: 'Search', exact: true }).click();
    await expect(page.getByText('amount-mismatch-runbook.md').first()).toBeVisible();
    await expect(page.getByText(/Cosine similarity/)).toBeVisible();
  });

  test('operator cannot see the knowledge upload form', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/ai/knowledge');
    await expect(page.getByRole('heading', { level: 1, name: 'Knowledge' })).toBeVisible();
    await expect(page.getByText('Upload is admin-only')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Upload document' })).toHaveCount(0);
    await expect(page.getByLabel(/Search runbooks/)).toBeVisible();
  });

  test('admin uploads a knowledge document and sees the summary', async ({ page }) => {
    await signInAs(page, ['ADMIN'], '/ai/knowledge');
    await expect(page.getByText('Upload a knowledge document')).toBeVisible();
    await page.locator('input[type="file"]').setInputFiles({
      name: 'new-runbook.md',
      mimeType: 'text/markdown',
      buffer: Buffer.from('# Runbook\nCheck the settlement file.'),
    });
    await page.getByLabel(/Document name/).fill('new-runbook.md');
    await page.getByRole('button', { name: 'Upload document' }).click();
    await expect(page.getByText('Document uploaded').first()).toBeVisible();
    await expect(page.getByText('new-runbook.md').first()).toBeVisible();
  });

  test('filters notifications, opens a delivery record and follows the exception link', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR'], '/notifications');
    await expect(page.getByRole('heading', { level: 1, name: 'Notifications' })).toBeVisible();
    await expect(page.getByText('High severity exception opened').first()).toBeVisible();

    await page.getByLabel('Status', { exact: true }).selectOption('FAILED');
    await expect(page).toHaveURL(/status=FAILED/);
    await expect(page.getByText('WEBHOOK').first()).toBeVisible();
    await expect(page.getByText('High severity exception opened')).toHaveCount(0);

    await page.getByLabel('Status', { exact: true }).selectOption('');
    await expect(page).toHaveURL(/\/notifications$/);
    await expect(page.getByText('High severity exception opened').first()).toBeVisible();
    await page.getByText('High severity exception opened').first().click();
    await expect(page).toHaveURL(new RegExp(`/notifications/${E2E_IDS.notification}$`));
    await expect(page.getByText('Delivery facts')).toBeVisible();
    await expect(
      page.getByText('A high severity exception was opened for TXN-20261217-0001.'),
    ).toBeVisible();

    await page
      .getByRole('link', { name: new RegExp(`Open exception ${E2E_IDS.exception}`) })
      .click();
    await expect(page).toHaveURL(new RegExp(`/reconciliation/exceptions/${E2E_IDS.exception}$`));
    await expect(page.getByText('Verified facts')).toBeVisible();
  });

  test('shows the delivery failure details for a failed notification', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], `/notifications/${E2E_IDS.notificationFailed}`);
    await expect(page.getByText('Delivery failure')).toBeVisible();
    await expect(page.getByText('Connection refused')).toBeVisible();
    await expect(page.getByText('Webhook delivery failed.')).toBeVisible();
    await expect(page.getByRole('button', { name: /send/i })).toHaveCount(0);
  });
});
