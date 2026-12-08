import { expect, test } from '@playwright/test';
import { MICROCKS, documentId, expectNoSimulation, loadSample, openFromMenu, runToEnd } from './support';

// E5, E6, E7, E9, E14: runs on the mocks from the form, recorded examples, the Mock URL, runs on implementations and
// the retry loop of a stateful mock. Builds on the document and API of 02.

test('a run launched from the form plays the steps on the mocks and shows their outputs', async ({ page }) => {
  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: 'Run readThenReprice' }).click();
  await expect(page.getByText('Each step calls the mocks of its linked API, for example /rest/API+Pastry+-+2.0/2.0.0.')).toBeVisible();
  // The Workflow choice keeps the workflows of this document only, not those of Order tracking (imported in 02b).
  const workflowChoice = page.getByRole('combobox', { name: 'Workflow' });
  await expect(workflowChoice.locator('optgroup')).toHaveCount(1);
  await expect(workflowChoice.locator('optgroup')).toHaveAttribute('label', 'API Pastry scenarios 1.0.0');
  await expect(workflowChoice.locator('option')).toHaveText([/^readThenReprice/, /^listThenReadFirst/]);
  await page.getByRole('textbox', { name: /^pastry/ }).fill('Eclair Cafe');
  await page.getByRole('textbox', { name: /^newPrice/ }).fill('2.6');
  await page.getByRole('button', { name: 'Run', exact: true }).click();
  await expect(page).toHaveURL(/\/workflows\/runs\//);
  await expect(page.getByText('Every step passed its success criteria.')).toBeVisible();
  await expect(page.getByText('$steps.reprice.outputs.price')).toBeVisible();
  await expect(page.getByText(/Baggage\s+microcks-workflow-run=/).first()).toBeVisible();
  await expectNoSimulation(page);
});

test('the recorded scenarios are played in one call and judged', async ({ page, request }) => {
  await loadSample('APIPastry-scenarios.arazzo-examples.yaml', false);
  const docId = await documentId(request, 'API Pastry scenarios');
  const res = await request.post(`${MICROCKS}/api/workflows/documents/${docId}/workflows/readThenReprice/examples/runs`, { data: {} });
  expect(res.ok()).toBeTruthy();
  const launches = (await res.json()) as { example: string; runId: string }[];
  expect(launches.map((l) => l.example)).toEqual(['eclair-repriced', 'millefeuille-repriced']);

  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: /Reads a pastry, then changes its price/ }).first().click();
  // The Runs tab counts the runs of the workflow: the form run, then the two examples.
  await expect(page.getByRole('tab', { name: /Runs\W*3$/ })).toBeVisible();
  await page.getByRole('tab', { name: /Runs/ }).click();
  await expect(page.getByText('Last 3 of 3 runs')).toBeVisible();
  await page.getByRole('tab', { name: /Scenarios/ }).click();
  await expect(page.getByText('Matches the scenario').first()).toBeVisible();
  await expect(page.getByText('eclair-repriced').first()).toBeVisible();
});

test('a workflow opens on its definition and what its Mock URL renders, a run is shown only once picked', async ({ page }) => {
  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: /Reads a pastry, then changes its price/ }).first().click();
  await expect(page.getByRole('button', { name: 'Definition' })).toHaveAttribute('aria-pressed', 'true');
  await expect(page.getByText('2 steps on pastryApi · takes pastry, newPrice · returns before, after.')).toBeVisible();
  const renders = page.getByRole('region', { name: 'What the workflow renders' });
  await expect(renders.getByText('/workflow/API+Pastry+scenarios/1.0.0/readThenReprice')).toBeVisible();
  await expect(renders.getByText('inputs of the scenario eclair-repriced')).toBeVisible();
  await expect(renders.getByLabel('Response body')).toContainText('"after": "$steps.reprice.outputs.price"');

  await page.getByRole('button', { name: /^#1/ }).click();
  await expect(page).toHaveURL(/[?&]run=1/);
  await expect(page.getByText('Run #1 passed')).toBeVisible();
  await expect(renders.getByText('outputs of run #1')).toBeVisible();
  await expect(renders.getByLabel('Response body')).toContainText('"after": 2.6');

  await page.getByRole('button', { name: 'Definition' }).click();
  await expect(page.getByText('Run #1 passed')).toBeHidden();
  await expectNoSimulation(page);
});

test('the Mock URL plays the workflow and answers its outputs, or why it failed', async ({ request }) => {
  const url = `${MICROCKS}/workflow/API%20Pastry%20scenarios/1.0.0/readThenReprice`;
  const ok = await request.post(url, { data: { pastry: 'Eclair Cafe', newPrice: 2.6 } });
  expect(ok.status()).toBe(200);
  expect(await ok.json()).toEqual({ before: 2.5, after: 2.6 });
  const missing = await request.post(url, { data: { pastry: 'Eclair Cafe' } });
  expect(missing.status()).toBe(400);
  expect(await missing.json()).toEqual({ reason: 'Missing input: newPrice' });
  const unknown = await request.post(`${MICROCKS}/workflow/API%20Pastry%20scenarios/9.9.9/readThenReprice`, { data: {} });
  expect(unknown.status()).toBe(404);
});

test('a run on the implementations calls the base URL of each source and reports an unreachable one', async ({ request }) => {
  const docId = await documentId(request, 'API Pastry scenarios');
  const inputs = { pastry: 'Eclair Cafe', newPrice: 2.6 };
  const reached = await runToEnd(request, docId, 'readThenReprice', { inputs, implementations: { pastryApi: `${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0` } });
  expect(reached.status).toBe('SUCCESS');
  const unreachable = await runToEnd(request, docId, 'readThenReprice', { inputs, implementations: { pastryApi: 'http://localhost:9/nothing' } });
  expect(unreachable.status).toBe('FAILURE');
  expect(unreachable.steps.map((s) => s.status)).toEqual(['FAILED', 'NOT_RUN']);
});

test('an input of the wrong type or a source the document does not link is refused, on runs and on the Mock URL', async ({ request }) => {
  const docId = await documentId(request, 'API Pastry scenarios');
  const runs = `${MICROCKS}/api/workflows/documents/${docId}/workflows/readThenReprice/runs`;
  const wrongType = await request.post(runs, { data: { inputs: { pastry: 'Eclair Cafe', newPrice: 'cheap' } } });
  expect(wrongType.status()).toBe(400);
  expect(await wrongType.text()).toBe('Invalid input newPrice: a number is expected, got cheap');
  const mockUrl = await request.post(`${MICROCKS}/workflow/API%20Pastry%20scenarios/1.0.0/readThenReprice`, { data: { pastry: 'Eclair Cafe', newPrice: 'cheap' } });
  expect(mockUrl.status()).toBe(400);
  expect(await mockUrl.json()).toEqual({ reason: 'Invalid input newPrice: a number is expected, got cheap' });
  const unknownSource = await request.post(runs, {
    data: { inputs: { pastry: 'Eclair Cafe', newPrice: 2.6 }, implementations: { pastryApi: `${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0`, nope: 'http://nope.example' } }
  });
  expect(unknownSource.status()).toBe(400);
  expect(await unknownSource.text()).toBe('Workflow readThenReprice cannot run: nope is not a linked source of API Pastry scenarios 1.0.0');
});

test('a retry loop polls a stateful mock until it is ready, one slot per attempt', async ({ request }) => {
  await loadSample('OrderStatus-openapi.yaml');
  await loadSample('OrderTracking.arazzo.yaml');
  await loadSample('OrderTracking.arazzo-metadata.yaml', false);
  const docId = await documentId(request, 'Order tracking');
  for (let i = 0; i < 2; i++) {
    const run = await runToEnd(request, docId, 'waitUntilReady', { inputs: { orderId: '42' } });
    expect(run.status).toBe('SUCCESS');
    expect(run.steps.map((s) => `${s.stepId}:${s.status}`)).toEqual(['pollStatus:FAILED', 'pollStatus:FAILED', 'pollStatus:PASSED', 'readOrder:PASSED']);
    expect(run.outputs).toEqual({ item: 'Eclair Cafe', status: 'ready' });
  }
});
