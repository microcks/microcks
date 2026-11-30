import { expect, test } from '@playwright/test';
import { MICROCKS, documentId, openFromMenu } from './support';

// E8: a verification session checks that an application calls the mocks the way the workflow says.

const mock = `${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0/pastry/Eclair%20Cafe`;

async function openSession(request: import('@playwright/test').APIRequestContext) {
  const docId = await documentId(request, 'API Pastry scenarios');
  const res = await request.post(`${MICROCKS}/api/workflows/sessions`, { data: { documentId: docId, workflowId: 'readThenReprice', inputs: { pastry: 'Eclair Cafe', newPrice: 2.6 } } });
  expect(res.status()).toBe(201);
  return ((await res.json()) as { id: string }).id;
}

const verify = async (request: import('@playwright/test').APIRequestContext, id: string) =>
  (await (await request.post(`${MICROCKS}/api/workflows/sessions/${id}/verification`)).json()) as { status: string; steps: { stepId: string; status: string }[] };

test('calls in the order of the workflow pass, with the session header or the W3C baggage', async ({ request }) => {
  for (const carrier of [(id: string) => ({ 'x-microcks-session': id }), (id: string) => ({ baggage: `foo=bar, microcks-session=${id}` })]) {
    const id = await openSession(request);
    expect((await request.get(mock, { headers: carrier(id) })).status()).toBe(200);
    expect((await request.patch(mock, { headers: carrier(id), data: { price: 2.6 } })).status()).toBe(200);
    expect((await verify(request, id)).status).toBe('SUCCESS');
  }
});

test('calls out of order fail the verification, and a closed session records nothing', async ({ request, page }) => {
  const id = await openSession(request);
  await request.patch(mock, { headers: { 'x-microcks-session': id }, data: { price: 2.6 } });
  await request.get(mock, { headers: { 'x-microcks-session': id } });
  const wrong = await verify(request, id);
  expect(wrong.status).toBe('FAILURE');
  expect(wrong.steps.map((s) => s.status)).toEqual(['PASSED', 'FAILED']);

  const closed = await openSession(request);
  expect((await request.delete(`${MICROCKS}/api/workflows/sessions/${closed}`)).status()).toBe(204);
  await request.get(mock, { headers: { 'x-microcks-session': closed } });
  expect((await verify(request, closed)).status).toBe('FAILURE');

  await page.goto('/');
  await openFromMenu(page, 'Workflows');
  await page.getByRole('link', { name: /Reads a pastry, then changes its price/ }).first().click();
  await page.getByRole('tab', { name: /Sessions/ }).click();
  await expect(page.getByText('Recent sessions')).toBeVisible();
  await expect(page.getByText(id).first()).toBeVisible();
});
