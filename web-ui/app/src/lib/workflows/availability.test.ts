import assert from 'node:assert/strict';
import { test } from 'node:test';
import { isAvailable, isFilterAvailable, PORTED, unavailableReason, type WorkflowFeature } from './availability.ts';

const FEATURES = Object.keys(PORTED) as WorkflowFeature[];

test('a feature that is not ported is unavailable, with a reason', () => {
  for (const feature of FEATURES.filter((f) => !PORTED[f])) {
    assert.equal(isAvailable(feature), false);
    assert.match(unavailableReason(feature) ?? '', /^Not available yet/);
  }
});

test('the features whose story is ported are available: Mock URL and sessions, not AI generation and edit', () => {
  for (const feature of ['ai-copilot', 'document-edit', 'mock-url', 'sessions'] as const) assert.equal(isAvailable(feature), PORTED[feature]);
  assert.deepEqual(FEATURES.filter((f) => PORTED[f]), ['mock-url', 'sessions']);
  for (const feature of FEATURES.filter((f) => PORTED[f])) assert.equal(unavailableReason(feature), undefined);
});

test('the Mock URL and Session filters are on: Microcks serves both kinds of run', () => {
  assert.equal(isFilterAvailable('mock-url'), true);
  assert.equal(isFilterAvailable('session'), true);
  for (const filter of ['any', 'all', 'mocks', 'implementations']) assert.equal(isFilterAvailable(filter), true);
});
