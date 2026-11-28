import { expect, test } from '@playwright/test';
import { expectNoSimulation, openFromMenu } from './support';

// E1, E2: a brand-new Microcks shows empty screens, never demo data, and the ids of the former demo data are unknown.

test('a fresh Microcks shows empty screens, with no demo data', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByRole('heading', { name: 'Cockpit' })).toBeVisible();
  await expectNoSimulation(page);

  await openFromMenu(page, 'Workflows');
  await expect(page.getByText('0 workflows · 0 Arazzo documents')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Bring your API workflows into Microcks' })).toBeVisible();
  await expectNoSimulation(page);

  await openFromMenu(page, 'APIs & Services');
  await expect(page.getByText(/^0 services/)).toBeVisible();
  await expectNoSimulation(page);

  await openFromMenu(page, 'Live traces');
  await expect(page.getByText('No call received yet. Call a mock or run a workflow.')).toBeVisible();
  await expect(page.getByText('live · 0 calls/min')).toBeVisible();
  await expectNoSimulation(page);
});

test('the ids of the former demo data are unknown to Microcks', async ({ page }) => {
  await page.goto('/workflows/pastry/restock-pastry');
  await expect(page.getByRole('heading', { name: 'This workflow does not exist' })).toBeVisible();
  await page.goto('/workflows/pastry/restock-pastry/run');
  await expect(page.getByText('Workflow not found')).toBeVisible();
  await page.goto('/workflows/runs/6729a1d27e4c0b5f93a8c214');
  await expect(page.getByText('This run could not be loaded')).toBeVisible();
  await expectNoSimulation(page);
});
