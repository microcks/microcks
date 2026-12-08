import { expect, test } from '@playwright/test';
import { join } from 'node:path';
import { MICROCKS, SAMPLES, documents, expectNoSimulation, openFromMenu } from './support';

// E3, E4c: an Arazzo document imported before its API waits for a link; once the API is imported, the source is
// linked in the dialog of the Workflows screen.

test('an Arazzo document imported before its API is stored with its source not linked', async ({ page, request }) => {
  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: 'Import Arazzo document' }).first().click();
  await page.locator('input[type=file]').first().setInputFiles(join(SAMPLES, 'APIPastry-scenarios.arazzo.yaml'));
  await expect(page.getByText('2 workflows discovered')).toBeVisible();
  await page.getByRole('button', { name: 'Import', exact: true }).click();
  await expect(page.getByText('Arazzo document imported', { exact: true }).first()).toBeVisible();

  const docs = await documents(request);
  expect(docs.map((d) => d.title)).toEqual(['API Pastry scenarios']);
  expect(docs[0]!.sources[0]!.link.linked).toBe(false);

  await openFromMenu(page, 'Workflows');
  await expect(page.getByText('2 workflows · 1 Arazzo document ·')).toBeVisible();
  await expect(page.getByText('pastryApi · not linked')).toBeVisible();
  // Counted as the mockup does: the distinct operations the steps call, found on the linked API.
  await expect(page.getByText('0 of 3 found')).toBeVisible();
  // Its contract is a relative path Microcks cannot read: no API is expected, nothing promises a link on import.
  await expect(page.getByText('The contract at ./APIPastry-openapi.yaml could not be read: link the API in the dialog, or import an ArazzoMetadata naming it.')).toBeVisible();
  await expectNoSimulation(page);
});

test('the API imported from the UI is linked to the source in the dialog', async ({ page, request }) => {
  await page.goto('/');
  await openFromMenu(page, 'Sources');
  await page.getByRole('link', { name: 'Add source' }).first().click();
  await page.locator('input[type=file]').first().setInputFiles(join(SAMPLES, 'APIPastry-openapi.yaml'));
  await expect(page.getByText('3 Operations discovered')).toBeVisible();
  await page.getByRole('button', { name: 'Import', exact: true }).click();
  await expect(page.getByText('Contract imported. The mock is live.')).toBeVisible();

  await openFromMenu(page, 'Workflows');
  // Never linked by file name, even when the uploaded API has the very name the document declares.
  await expect(page.getByText('pastryApi · not linked')).toBeVisible();
  await page.getByRole('button', { name: 'Link sources' }).click();
  const dialog = page.getByRole('dialog');
  await expect(dialog.getByText('Link pastryApi')).toBeVisible();
  await dialog.getByText('API Pastry - 2.0').first().click();
  await dialog.getByRole('button', { name: 'Link this API' }).click();
  await expect(page.getByText('pastryApi → API Pastry - 2.0 2.0.0 linked')).toBeVisible();
  await expect(page.getByText('3 of 3 found')).toBeVisible();
  // Microcks keeps the links, not a file: no ArazzoMetadata file name is shown as if one had been imported.
  await expect(page.getByText('Links kept by Microcks')).toBeVisible();
  expect(await page.locator('body').innerText()).not.toContain('.arazzo-metadata.yaml');

  const docs = await documents(request);
  expect(docs[0]!.sources[0]!.link).toMatchObject({ sourceName: 'pastryApi', linked: true, apiName: 'API Pastry - 2.0' });
  const services = await (await request.get(`${MICROCKS}/api/services`)).json();
  expect(services.map((s: { name: string }) => s.name)).toEqual(['API Pastry - 2.0']);
});
