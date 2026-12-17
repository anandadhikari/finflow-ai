import { expect, test } from '@playwright/test';

import { E2E_IDS, mockApi } from '../fixtures/mock-api';

async function signIn(page: import('@playwright/test').Page, roles: string[] = ['OPERATOR']) {
  await mockApi(page, roles);
  await page.goto('/login');
  await page.getByLabel(/Username/).fill(roles.includes('ADMIN') ? 'admin' : 'operator');
  await page.getByLabel(/Password/).fill('secret');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
}

test.describe('mocked shell and auth journeys', () => {
  test('signed-out user is redirected to login, signs in and opens transactions', async ({
    page,
  }) => {
    await mockApi(page);
    await page.goto('/');
    await expect(page).toHaveURL(/\/login/);
    await expect(
      page.getByRole('heading', { level: 1, name: 'Sign in to FinFlow AI' }),
    ).toBeVisible();
    await page.getByLabel(/Username/).fill('operator');
    await page.getByLabel(/Password/).fill('secret');
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page).toHaveURL(/\/dashboard$/);
    await expect(
      page.getByRole('heading', { level: 1, name: 'Operations overview' }),
    ).toBeVisible();
    await expect(page.getByRole('link', { name: 'Admin operations' })).toHaveCount(0);

    await page.getByRole('link', { name: 'Transactions', exact: true }).click();
    await expect(page).toHaveURL(/\/transactions$/);
    await expect(page.getByRole('heading', { level: 1, name: 'Transactions' })).toBeVisible();
    await expect(page.getByText('TXN-20261217-0001').first()).toBeVisible();
  });

  test('operator cannot open admin operations and sees the forbidden page', async ({ page }) => {
    await signIn(page, ['OPERATOR']);
    await page.goto('/admin/operations');
    await expect(
      page.getByRole('heading', { level: 1, name: 'You do not have access' }),
    ).toBeVisible();
  });

  test('admin sees admin operations and can open the replay tab', async ({ page }) => {
    await signIn(page, ['ADMIN']);
    await expect(page.getByRole('link', { name: 'Admin operations' })).toBeVisible();
    await page.goto('/admin/operations');
    await expect(page.getByRole('heading', { level: 1, name: 'Admin operations' })).toBeVisible();
    await page.getByRole('tab', { name: 'Dead-letter replay' }).click();
    await expect(page.getByLabel('Consumer mapping')).toBeVisible();
  });

  test('unknown entity id shows a resource not-found state', async ({ page }) => {
    await signIn(page, ['OPERATOR']);
    await page.goto('/transactions/00000000-0000-4000-8000-000000000999');
    await expect(
      page.getByRole('heading', { level: 1, name: 'Transaction not found' }),
    ).toBeVisible();
  });

  test('an unknown route shows the not-found page', async ({ page }) => {
    await signIn(page, ['OPERATOR']);
    await page.goto('/does-not-exist');
    await expect(page.getByRole('heading', { level: 1, name: 'Page not found' })).toBeVisible();
  });

  test('exchange route mock sanity', async ({ page }) => {
    await signIn(page, ['ADMIN']);
    await page.goto(`/reconciliation/exceptions/${E2E_IDS.exception}`);
    await expect(page.getByText('Verified facts')).toBeVisible();
  });
});
