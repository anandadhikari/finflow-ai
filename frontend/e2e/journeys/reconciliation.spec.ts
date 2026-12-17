import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

test.describe('mocked journeys: settlements and reconciliation exceptions', () => {
  test('uploads a settlement CSV, runs reconciliation and opens the batch', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/reconciliation/settlements');
    await expect(page.getByRole('heading', { level: 1, name: 'Settlements' })).toBeVisible();

    await page.locator('input[type="file"]').setInputFiles({
      name: 'settlement.csv',
      mimeType: 'text/csv',
      buffer: Buffer.from(
        'external_reference,transaction_reference,amount,currency,settlement_status\nEXT-1,TXN-20261217-0001,2400.00,INR,SETTLED\n',
      ),
    });
    await page.getByLabel(/Source/).fill('GATEWAY_CSV');
    await page.getByLabel(/Business date/).fill('2026-12-17');
    await page.getByRole('button', { name: 'Upload settlement' }).click();

    await expect(page.getByText('Settlement uploaded').first()).toBeVisible();
    await expect(page.getByText('BATCH-20261217-0001').first()).toBeVisible();
    await expect(page.getByRole('link', { name: 'BATCH-20261217-0001' }).last()).toBeVisible();

    await page.getByRole('button', { name: 'Run reconciliation' }).click();
    await expect(page.getByText('Run summary')).toBeVisible();
    await expect(page.getByText(/exceptions created 2/)).toBeVisible();
    await expect(page.getByRole('button', { name: 'Run reconciliation' })).toBeDisabled();

    await page.getByRole('link', { name: 'Open batch results' }).click();
    await expect(page).toHaveURL(new RegExp(`/reconciliation/batches/${E2E_IDS.batch}$`));
    await expect(page.getByRole('heading', { level: 1 })).toContainText('BATCH-20261217-0001');
  });

  test('runs a RECEIVED batch, filters findings and links to the batch exceptions', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR'], `/reconciliation/batches/${E2E_IDS.batch}`);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('BATCH-20261217-0001');
    await expect(page.getByText('TXN-20261217-0001').first()).toBeVisible();

    await page.getByRole('button', { name: 'Run reconciliation' }).click();
    const dialog = page.getByRole('dialog', { name: 'Run reconciliation for this batch?' });
    await dialog.getByRole('button', { name: 'Run reconciliation' }).click();
    await expect(page.getByText('Reconciliation summary')).toBeVisible();

    await page.getByLabel(/Filter match status/).selectOption('AMOUNT_MISMATCH');
    await expect(page).toHaveURL(/matchStatus=AMOUNT_MISMATCH/);
    await expect(page.getByText('TXN-20261217-0001').first()).toBeVisible();
    await expect(page.getByText('TXN-20261217-0002')).toHaveCount(0);

    await page.getByRole('link', { name: /View exceptions for this batch/ }).click();
    await expect(page).toHaveURL(
      new RegExp(`/reconciliation/exceptions\\?batchId=${E2E_IDS.batch}$`),
    );
    await expect(page.getByRole('heading', { level: 1, name: 'Exceptions' })).toBeVisible();
  });

  test('filters the exceptions queue and opens an exception', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/reconciliation/exceptions');
    await expect(page.getByText('Open total')).toBeVisible();
    await page.getByLabel('Status', { exact: true }).selectOption('OPEN');
    await page.getByLabel('Severity', { exact: true }).selectOption('HIGH');
    await page.getByRole('button', { name: 'Apply' }).click();

    await expect(page).toHaveURL(/status=OPEN/);
    await expect(page).toHaveURL(/severity=HIGH/);
    await expect(page.getByText('TXN-20261217-0001').first()).toBeVisible();
    await expect(page.getByText('TXN-20261217-0002')).toHaveCount(0);

    await page.getByText('TXN-20261217-0001').first().click();
    await expect(page).toHaveURL(new RegExp(`/reconciliation/exceptions/${E2E_IDS.exception}$`));
    await expect(page.getByText('Verified facts')).toBeVisible();
  });

  test('assigns, investigates, resolves and reopens an exception', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], `/reconciliation/exceptions/${E2E_IDS.exception}`);
    await expect(page.getByText('Verified facts')).toBeVisible();

    await page.getByRole('button', { name: 'Assign', exact: true }).click();
    const assignDialog = page.getByRole('dialog', { name: 'Assign exception' });
    await assignDialog.getByLabel(/Assigned to/).fill('operator-2');
    await assignDialog.getByRole('button', { name: 'Assign exception' }).click();
    await expect(page.getByText('operator-2').first()).toBeVisible();

    await page.getByRole('button', { name: 'Investigate' }).click();
    await expect(page.getByText('Model answer')).toBeVisible();
    await expect(
      page.getByText('The settlement amount is lower than the internal transaction amount.'),
    ).toBeVisible();
    await expect(page.getByText('amount-mismatch-runbook.md').first()).toBeVisible();

    await page.getByRole('button', { name: 'Resolve exception' }).click();
    const resolveDialog = page.getByRole('dialog', { name: 'Resolve exception' });
    await resolveDialog.getByRole('button', { name: 'Resolve exception' }).click();
    await expect(resolveDialog.getByText('Enter a note for the audit record.')).toBeVisible();
    await resolveDialog.getByLabel(/Resolution notes/).fill('Matched manually');
    await resolveDialog.getByRole('button', { name: 'Resolve exception' }).click();
    await expect(page.getByText('Resolved').first()).toBeVisible();
    await expect(page.getByText('Matched manually')).toBeVisible();

    await page.getByRole('button', { name: 'Reopen exception' }).click();
    const reopenDialog = page.getByRole('dialog', { name: 'Reopen exception' });
    await reopenDialog.getByLabel(/Reopen reason/).fill('Wrong resolution');
    await reopenDialog.getByRole('button', { name: 'Reopen exception' }).click();
    await expect(page.getByRole('button', { name: 'Resolve exception' })).toBeVisible();
  });

  test('shows the 409 conflict alert when an exception changed', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], `/reconciliation/exceptions/${E2E_IDS.exception}`);
    await page.route(`**/api/v1/reconciliation/exceptions/${E2E_IDS.exception}`, (route) => {
      if (route.request().method() !== 'PATCH') return route.fallback();
      return route.fulfill({
        status: 409,
        headers: {
          'Access-Control-Allow-Origin': '*',
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          status: 409,
          error: 'Conflict',
          message: 'Exception is already resolved',
          path: `/api/v1/reconciliation/exceptions/${E2E_IDS.exception}`,
        }),
      });
    });
    await expect(page.getByText('Verified facts')).toBeVisible();
    await page.getByRole('button', { name: 'Resolve exception' }).click();
    const dialog = page.getByRole('dialog', { name: 'Resolve exception' });
    await dialog.getByLabel(/Resolution notes/).fill('Trying to resolve');
    await dialog.getByRole('button', { name: 'Resolve exception' }).click();
    await expect(page.getByText('Action failed')).toBeVisible();
    await expect(page.getByText(/already in another state/)).toBeVisible();
  });

  test('insights window selector updates the URL and charts show table alternatives', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR'], '/reconciliation/insights');
    await expect(
      page.getByRole('heading', { level: 1, name: 'Reconciliation insights' }),
    ).toBeVisible();
    await page.getByLabel('Insights window').selectOption('30');
    await expect(page).toHaveURL(/days=30/);
    await expect(page.getByRole('img', { name: 'Open exceptions by severity' })).toBeVisible();

    await page.getByRole('button', { name: 'Show table' }).first().click();
    await expect(page.getByRole('columnheader', { name: 'Severity' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Show chart' }).first()).toBeVisible();
  });
});
