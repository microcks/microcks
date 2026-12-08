import { expect, type APIRequestContext, type Page } from '@playwright/test';
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { upload } from '../scripts/seed-workflows.mjs';

/** The Microcks the suite started (see playwright.config.ts). */
export const MICROCKS = process.env.E2E_MICROCKS_URL ?? 'http://localhost:18080';

/** The samples of the repository, the only data the suite loads. */
export const SAMPLES = join(import.meta.dirname, '..', '..', '..', 'samples');

/** Small Arazzo documents Microcks must refuse, kept with the backend tests. */
export const REFUSED = join(import.meta.dirname, '..', '..', '..', 'app', 'src', 'test', 'resources', 'io', 'microcks', 'service', 'arazzo');

/** Loads a sample through the public API, as a script would. */
export const loadSample = (file: string, mainArtifact = true) => upload(MICROCKS, file, mainArtifact);

/** Opens a screen from the side navigation, as a user would. */
export async function openFromMenu(page: Page, name: string) {
  await page.getByRole('navigation').getByRole('link', { name, exact: true }).first().click();
  await page.waitForLoadState('domcontentloaded');
}

/** Words and hosts that only demo data would show: none may appear once the UI reads Microcks only. */
export async function expectNoSimulation(page: Page) {
  const body = await page.locator('body').innerText();
  expect(body).not.toMatch(/Demo data|Simulated|placeholder|Prototype states|acme\.io|microcks\.local/i);
}

export interface DocumentSummary {
  id: string;
  title: string;
  version: string;
  sources: { link: { sourceName: string; linked: boolean; apiName?: string } }[];
}

export async function documents(request: APIRequestContext): Promise<DocumentSummary[]> {
  const res = await request.get(`${MICROCKS}/api/workflows/documents`);
  expect(res.ok()).toBeTruthy();
  return (await res.json()) as DocumentSummary[];
}

export async function documentId(request: APIRequestContext, title: string): Promise<string> {
  const doc = (await documents(request)).find((d) => d.title === title);
  expect(doc, `document ${title}`).toBeTruthy();
  return doc!.id;
}

/** Launches a run through the API and waits until the minion reports its end. */
export async function runToEnd(request: APIRequestContext, docId: string, workflowId: string, body: object) {
  const launched = await request.post(`${MICROCKS}/api/workflows/documents/${docId}/workflows/${workflowId}/runs`, { data: body });
  expect(launched.status(), await launched.text()).toBe(201);
  const { id } = (await launched.json()) as { id: string };
  let run: { status: string; steps: { stepId: string; status: string; statusCode?: number }[]; outputs?: Record<string, unknown> } | undefined;
  await expect
    .poll(async () => {
      run = await (await request.get(`${MICROCKS}/api/workflows/runs/${id}`)).json();
      return run!.status;
    })
    .not.toBe('IN_PROGRESS');
  return run!;
}

export const fileOf = (dir: string, name: string) => readFile(join(dir, name));
