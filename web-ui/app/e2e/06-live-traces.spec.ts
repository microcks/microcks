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
