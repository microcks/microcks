import assert from 'node:assert/strict';
import { test } from 'node:test';
import { ruleSummary } from './dispatch.ts';

test('a script dispatcher is summarized by its size, not printed', () => {
  assert.equal(ruleSummary('JS', '// generated\nconst now = Date.now();\nreturn "ok";'), 'script · 3 lines');
  assert.equal(ruleSummary('GROOVY', 'return "ok"'), 'script · 1 line');
});

test('another rule is kept on one line', () => {
  assert.equal(ruleSummary('JSON_BODY', '{\n  "exp": "/kind"\n}'), '{ "exp": "/kind" }');
});

test('no rule gives nothing to show', () => {
  assert.equal(ruleSummary('URI_PARTS', ''), '');
  assert.equal(ruleSummary('SCRIPT', undefined), '');
});
