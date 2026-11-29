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
  // Times are the viewer's local time, not UTC.
  const shown = (await row.locator('.tr2-time').innerText()).slice(0, 5);
  const now = new Date();
  const local = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`;
  const before = new Date(now.getTime() - 60_000);
  expect([local, `${String(before.getHours()).padStart(2, '0')}:${String(before.getMinutes()).padStart(2, '0')}`]).toContain(shown);
  // Every edge of the call graph starts and ends at the centre of its nodes, whatever their number.
  const offsets = await page.evaluate(() => {
    const centre = (el: Element) => { const r = el.getBoundingClientRect(); return r.top + r.height / 2; };
    const cols = [...document.querySelectorAll('.tr2-graph-col')].map((c) => [...c.querySelectorAll('.tr2-node')].map(centre));
    return [...document.querySelectorAll('.tr2-graph-edges')].flatMap((layer, i) =>
      [...layer.querySelectorAll('svg')].flatMap((svg) => {
        const r = svg.getBoundingClientRect();
        const h = Number(svg.getAttribute('viewBox')!.split(' ')[3]);
        const [, y1, y2] = svg.querySelector('path')!.getAttribute('d')!.match(/M0 ([\d.]+) L100 ([\d.]+)/)!.map(Number);
        const near = (y: number, list: number[]) => Math.min(...list.map((c) => Math.abs(c - y)));
        return [near(r.top + (y1! * r.height) / h, cols[i]!), near(r.top + (y2! * r.height) / h, cols[i + 1]!)];
      })
    );
  });
  expect(offsets.length).toBeGreaterThan(0);
  for (const offset of offsets) expect(offset).toBeLessThan(1);
  await expectNoSimulation(page);
});

test('the calls of one trace its client did not sample are each shown and counted once', async ({ page, request }) => {
  // A .NET client sends every call of a request in that request's trace, flagged not sampled (-00), and Microcks sends
  // the whole trace again each time a call of it ends.
  const traceparent = (span: string) => ({ traceparent: `00-5bf92f3577b34da6a3ce929d0e0e4736-${span}-00` });
  expect((await request.get(`${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0/pastry/Eclair Cafe`, { headers: traceparent('00f067aa0ba902b1') })).status()).toBe(200);
  await page.goto('/');
  await openFromMenu(page, 'Live traces');
  await expect(page.getByRole('heading', { name: 'Latest calls' })).toBeVisible();
  await page.waitForTimeout(1000);
  expect((await request.get(`${MICROCKS}/rest/API+Pastry+-+2.0/2.0.0/pastry/Millefeuille`, { headers: { ...traceparent('00f067aa0ba902b2'), 'user-agent': 'LateClient/1.0' } })).status()).toBe(200);
  const list = page.getByRole('region', { name: 'Latest calls' });
  await expect(list.getByRole('button', { name: /Millefeuille/ }).first()).toBeVisible();
  await page.waitForTimeout(1000);
  // "newest first · 4 calls", or "newest first · 50 of 63 shown" when the list is cut: the second number is the total.
  const listed = Number((await page.getByText(/newest first · \d+/).innerText()).match(/(\d+) (?:calls?|shown)$/)![1]);
  const counted = Number((await page.locator('.tr2-stats > *').filter({ hasText: /^calls/ }).first().innerText()).match(/\d+/)![0]);
  expect(counted).toBe(listed);
  // A call received after the page opened is drawn too, with its client, even one the page had never seen.
  await expect(page.getByRole('button', { name: /^Client LateClient/ })).toBeVisible();
});
