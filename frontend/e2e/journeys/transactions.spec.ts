import { expect, test } from '@playwright/test';

import { E2E_IDS } from '../fixtures/mock-api';
import { signInAs } from '../fixtures/session';

test.describe('mocked journeys: transactions and payments', () => {
  test('creates a transaction with an idempotency key and opens its detail page', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR'], '/transactions/new');
    await expect(page.getByRole('heading', { level: 1, name: 'New transaction' })).toBeVisible();

    await page.getByLabel(/Customer ID/).fill(E2E_IDS.customer);
    await page.getByLabel(/Amount/).fill('2500.00');
    const idempotencyKey = await page
      .locator('code')
      .filter({ hasText: /-/ })
      .first()
      .textContent();
    expect(idempotencyKey).toBeTruthy();
    await page.getByRole('button', { name: 'Create transaction' }).click();

    await expect(page).toHaveURL(/\/transactions\/[0-9a-f-]+$/);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('TXN-20261217-0003');
    await expect(page.getByText('Created').first()).toBeVisible();
    await expect(page.getByText('TransactionCreated')).toBeVisible();
  });

  test('filters the transaction list from the URL and clears filters', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/transactions?status=SUCCESS');
    await expect(page.getByRole('heading', { level: 1, name: 'Transactions' })).toBeVisible();
    await expect(page.getByRole('region', { name: 'Transactions table' })).toBeVisible();
    await expect(page.getByText('TXN-20261217-0001')).toBeVisible();
    await expect(page.getByText('TXN-20261217-0002')).toHaveCount(0);

    await page.getByRole('button', { name: 'Clear', exact: true }).click();
    await expect(page).toHaveURL(/\/transactions$/);
    await expect(page.getByText('TXN-20261217-0002')).toBeVisible();
  });

  test('cancels a CREATED transaction after confirming the dialog', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], `/transactions/${E2E_IDS.transaction2}`);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('TXN-20261217-0002');
    await expect(page.getByText('Waiting for Kafka').first()).toBeVisible();

    await page.getByRole('button', { name: 'Cancel transaction' }).click();
    const dialog = page.getByRole('dialog', { name: 'Cancel this transaction?' });
    await expect(dialog).toBeVisible();
    await dialog.getByRole('button', { name: 'Cancel transaction' }).click();

    await expect(page.getByText('Transaction cancelled')).toBeVisible();
    await expect(page.getByRole('heading', { level: 1 })).toContainText('Cancelled');
    await expect(page.getByRole('button', { name: 'Cancel transaction' })).toBeDisabled();
  });

  test('refunds a SUCCESS transaction and shows the refunded state', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], `/transactions/${E2E_IDS.transaction}`);
    await expect(page.getByRole('heading', { level: 1 })).toContainText('TXN-20261217-0001');
    await page.getByRole('button', { name: 'Refund transaction' }).click();
    const dialog = page.getByRole('dialog', { name: 'Refund this transaction?' });
    await dialog.getByRole('button', { name: 'Refund transaction' }).click();

    await expect(page.getByText('Refund requested')).toBeVisible();
    await expect(page.getByText('Refunded').first()).toBeVisible();
    await expect(page.getByRole('button', { name: 'Refund transaction' })).toBeDisabled();
  });

  test('looks up a payment, shows attempts and retries it', async ({ page }) => {
    await signInAs(page, ['OPERATOR'], '/payments');
    await expect(page.getByRole('heading', { level: 1, name: 'Payments' })).toBeVisible();

    await page.getByRole('button', { name: 'Open payment' }).click();
    await expect(page.getByText('Enter a valid payment UUID.')).toBeVisible();

    await page.getByLabel(/Payment ID/).fill(E2E_IDS.payment);
    await page.getByRole('button', { name: 'Open payment' }).click();
    await expect(page).toHaveURL(new RegExp(`/payments/${E2E_IDS.payment}$`));
    await expect(page.getByText('GW-REF-0001')).toBeVisible();
    await expect(page.getByText('Attempt 1')).toBeVisible();
    await expect(page.getByText('GATEWAY_TIMEOUT').first()).toBeVisible();

    await page.getByRole('button', { name: 'Retry payment' }).click();
    const dialog = page.getByRole('dialog', { name: 'Retry this payment?' });
    await dialog.getByRole('button', { name: 'Retry payment' }).click();
    await expect(page.getByText('Payment retry requested')).toBeVisible();
    await expect(page.getByText('Attempt 2')).toBeVisible();
    await expect(page.getByRole('button', { name: 'Retry payment' })).toHaveCount(0);
  });

  test('shows the 503 circuit-open guidance on payment retry without claiming a charge', async ({
    page,
  }) => {
    await signInAs(page, ['OPERATOR'], `/payments/${E2E_IDS.payment}`);
    await page.route('**/api/v1/payments/*/retry', (route) =>
      route.fulfill({
        status: 503,
        headers: {
          'Access-Control-Allow-Origin': '*',
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          status: 503,
          error: 'Service Unavailable',
          message: 'Payment gateway circuit is open',
          path: '/api/v1/payments/retry',
        }),
      }),
    );
    await expect(page.getByText('GW-REF-0001')).toBeVisible();
    await page.getByRole('button', { name: 'Retry payment' }).click();
    await page
      .getByRole('dialog', { name: 'Retry this payment?' })
      .getByRole('button', { name: 'Retry payment' })
      .click();
    await expect(page.getByText(/nothing was charged and the payment stays PENDING/)).toBeVisible();
  });
});
