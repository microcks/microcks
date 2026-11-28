import assert from 'node:assert/strict';
import { test } from 'node:test';
import { didNotStart, notStartedExplanation } from './run-start.ts';

const step = (status: 'passed' | 'failed' | 'not-run') => ({ status }) as never;

test('a failed run in which no step was called did not start', () => {
  assert.equal(didNotStart({ status: 'FAILURE', steps: [step('not-run'), step('not-run')] }), true);
  assert.equal(didNotStart({ status: 'FAILURE', steps: [] }), true);
});

test('a run that called a step, or did not fail, started', () => {
  assert.equal(didNotStart({ status: 'FAILURE', steps: [step('failed'), step('not-run')] }), false);
  assert.equal(didNotStart({ status: 'SUCCESS', steps: [step('passed')] }), false);
  assert.equal(didNotStart({ status: 'RUNNING', steps: [step('not-run')] }), false);
});

test('the explanation gives the reason Microcks gave, else says it could not start the run', () => {
  assert.equal(
    notStartedExplanation({ message: 'The Arazzo minion at http://localhost:8082 did not receive the run' }),
    'The Arazzo minion at http://localhost:8082 did not receive the run. No step was called.'
  );
  assert.equal(notStartedExplanation({ message: 'Already a sentence.' }), 'Already a sentence. No step was called.');
  assert.equal(notStartedExplanation({}), 'Microcks could not start the run. No step was called.');
});
