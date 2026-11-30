import { expect, test } from '@playwright/test';
import { documents, loadSample, openFromMenu } from './support';

// E4, E4b: as in the mockup, a source expecting an API (named by an ArazzoMetadata or a readable contract) says which
// one, and importing that API links it, by title and version, with nothing else to do.

test('a source expecting an API is linked as soon as that API is imported', async ({ page, request }) => {
  await loadSample('OrderTracking.arazzo.yaml');
  await loadSample('OrderTracking.arazzo-metadata.yaml', false);
  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await expect(page.getByText('Order status 1.0.0 is not in Microcks yet: import it first, or pick the API to link in the dialog.')).toBeVisible();
  expect((await documents(request)).find((d) => d.title === 'Order tracking')!.sources[0]!.link.linked).toBe(false);

  await loadSample('OrderStatus-openapi.yaml');
  expect((await documents(request)).find((d) => d.title === 'Order tracking')!.sources[0]!.link).toMatchObject({ linked: true, apiName: 'Order status' });
  await openFromMenu(page, 'APIs & Services');
  await openFromMenu(page, 'Workflows');
  await expect(page.getByText('orderStatusApi · not linked')).toHaveCount(0);
  await expect(page.getByText('Order status 1.0.0 is not in Microcks yet')).toHaveCount(0);
});
