import assert from 'node:assert/strict';
import { test } from 'node:test';
import { stackDrops } from './loom-drops.ts';

const columns: Record<string, number> = { checkAccount: 1, companyIdentity: 2, legalEvents: 2, financials: 2, $outputs: 3 };
const col = (to: string) => columns[to] ?? 0;

test('steps of one column that use a value the same way share one pill, with how many they are', () => {
  const pills = stackDrops(
    [
      { to: 'checkAccount', label: 'siren · path' },
      { to: 'companyIdentity', label: 'siren · path' },
      { to: 'legalEvents', label: 'siren · path' },
      { to: 'financials', label: 'siren · path' }
    ],
    col
  );
  assert.deepEqual(pills.map((p) => [p.column, p.label, p.to.length]), [[1, 'siren · path', 1], [2, 'siren · path ×3', 3]]);
});

test('different uses in one column are listed in one pill', () => {
  const pills = stackDrops([{ to: 'companyIdentity', label: 'siren · path' }, { to: 'legalEvents', label: 'q · query' }], col);
  assert.deepEqual(pills.map((p) => p.label), ['siren · path, q · query']);
});

test('a pill is idle only when every drop in it is idle, and a wrong value keeps its own pill', () => {
  const pills = stackDrops(
    [
      { to: 'companyIdentity', label: 'siren · path', idle: true },
      { to: 'legalEvents', label: 'siren · path' },
      { to: 'financials', label: 'siren · path', bad: '"123"' }
    ],
    col
  );
  assert.deepEqual(pills.map((p) => [p.label, p.idle, p.bad]), [['siren · path ×2', false, undefined], ['siren · path · got "123"', false, '"123"']]);
});
