import { expect, test } from '@playwright/test';
import { MICROCKS, expectNoSimulation, openFromMenu } from './support';

// E15: Live traces shows the calls Microcks records on its mocks, as they come.

test('a call to a mock appears in Live traces with what Microcks recorded', async ({ page, request }) => {
  await page.goto('/');
  await openFromMenu(page, 'Live traces');
  await expect(page.getByRole('heading', { name: 'Latest calls' })).toBeVisible();
  await page.waitForTimeout(1000);
  expect((await request.get(`${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0/pastry/Millefeuille`)).status()).toBe(200);
  const row = page.getByRole('region', { name: 'Latest calls' }).getByRole('button', { name: /Millefeuille/ }).first();
  await expect(row).toBeVisible();
  await row.click();
  const detail = page.getByRole('region', { name: /Millefeuille/ }).or(page.locator('section.tr2-detail'));
  await expect(detail.getByText('URI_PARTS · name')).toBeVisible();
  await expect(detail.getByText('response selected · Millefeuille · 200')).toBeVisible();
  await expectNoSimulation(page);
});
