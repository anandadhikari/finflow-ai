import { expect, type Page } from '@playwright/test';

import { mockApi } from './mock-api';

/** Install the API mock, open a route as a signed-in user and wait for the shell. */
export async function signInAs(
  page: Page,
  roles: string[] = ['OPERATOR'],
  path = '/dashboard',
): Promise<void> {
  await mockApi(page, roles);
  await page.goto('/login');
  await page.getByLabel(/Username/).fill(roles.includes('ADMIN') ? 'admin' : 'operator');
  await page.getByLabel(/Password/).fill('secret');
  await page.getByRole('button', { name: 'Sign in' }).click();
  await expect(page).toHaveURL(/\/dashboard$/);
  if (path !== '/dashboard') await page.goto(path);
  await expect(page.getByRole('main')).toBeVisible();
}
