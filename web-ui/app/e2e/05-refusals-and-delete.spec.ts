import { expect, test } from '@playwright/test';
import { MICROCKS, REFUSED, SAMPLES, documentId, documents, fileOf } from './support';

// E11, E12: refused documents store nothing; a deleted document leaves nothing behind.

async function uploadFile(request: import('@playwright/test').APIRequestContext, dir: string, name: string, content?: Buffer) {
  return request.post(`${MICROCKS}/api/artifact/upload?mainArtifact=true`, {
    multipart: { file: { name, mimeType: 'application/yaml', buffer: content ?? (await fileOf(dir, name)) } }
  });
}

test('documents outside the supported subset are refused whole, with the reason', async ({ request }) => {
  const before = (await documents(request)).length;
  for (const [file, reason] of [
    ['unsupported-version.arazzo.yaml', 'Unsupported Arazzo version: 2.0.0'],
    ['step-goto.arazzo.yaml', 'Unsupported action type: goto'],
    ['no-info.arazzo.yaml', 'Invalid Arazzo document: info.title is required'],
    ['unparseable.arazzo.yaml', 'Arazzo document cannot be parsed as YAML or JSON']
  ]) {
    const res = await uploadFile(request, REFUSED, file);
    expect(res.status(), file).toBe(400);
    expect(await res.text()).toContain(reason);
  }
  expect((await documents(request)).length).toBe(before);
});

test('a deleted document takes its runs, sessions and Mock URL with it', async ({ request }) => {
  const copy = (await fileOf(SAMPLES, 'OrderTracking.arazzo.yaml')).toString().replace('title: Order tracking', 'title: Order tracking copy');
  expect((await uploadFile(request, SAMPLES, 'OrderTrackingCopy.arazzo.yaml', Buffer.from(copy))).status()).toBe(201);
  const metadata = (await fileOf(SAMPLES, 'OrderTracking.arazzo-metadata.yaml')).toString().replace('name: Order tracking', 'name: Order tracking copy');
  const linked = await request.post(`${MICROCKS}/api/artifact/upload?mainArtifact=false`, {
    multipart: { file: { name: 'OrderTrackingCopy.arazzo-metadata.yaml', mimeType: 'application/yaml', buffer: Buffer.from(metadata) } }
  });
  expect(linked.status()).toBe(201);
  const docId = await documentId(request, 'Order tracking copy');
  const mockUrl = `${MICROCKS}/workflow/Order%20tracking%20copy/1.0.0/readUnlessPreparing`;
  expect((await request.post(mockUrl, { data: { orderId: '7' } })).status()).toBe(200);
  const session = (await (await request.post(`${MICROCKS}/api/workflows/sessions`, { data: { documentId: docId, workflowId: 'readUnlessPreparing' } })).json()) as { id: string };

  expect((await request.delete(`${MICROCKS}/api/workflows/documents/${docId}`)).status()).toBe(204);
  expect((await documents(request)).some((d) => d.id === docId)).toBe(false);
  const runs = await request.get(`${MICROCKS}/api/workflows/documents/${docId}/runs`);
  expect(runs.status() === 404 || ((await runs.json()) as unknown[]).length === 0, 'no run left').toBe(true);
  expect((await request.get(`${MICROCKS}/api/workflows/sessions/${session.id}`)).status()).toBe(404);
  expect((await request.post(mockUrl, { data: { orderId: '7' } })).status()).toBe(404);
});
