import { expect, test } from '@playwright/test';
import { execSync } from 'node:child_process';
import { openFromMenu } from './support';

// E13: when the Arazzo minion does not receive a run, the run page says so. Runs last: it stops the minion of the suite.

test('a run the minion does not receive says why, and that no step was called', async ({ page }) => {
  execSync(`lsof -tiTCP:${process.env.E2E_MINION_PORT ?? 18082} -sTCP:LISTEN | xargs kill`);
  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: 'Run readThenReprice' }).click();
  await page.getByRole('textbox', { name: /^pastry/ }).fill('Eclair Cafe');
  await page.getByRole('textbox', { name: /^newPrice/ }).fill('2.6');
  await page.getByRole('button', { name: 'Run', exact: true }).click();
  await expect(page).toHaveURL(/\/workflows\/runs\//);
  await expect(page.getByText(/did not receive the run\. No step was called\./)).toBeVisible();
  await expect(page.getByText('Did not start').first()).toBeVisible();
  await expect(page.getByText('Runs to its end')).toHaveCount(0);
  // The history says the same, and counts the runs of the workflow, not the number of the last run of its document.
  await page.getByRole('link', { name: 'readThenReprice', exact: true }).first().click();
  await page.getByRole('tab', { name: /Runs/ }).click();
  await expect(page.getByText('Did not start').first()).toBeVisible();
});
