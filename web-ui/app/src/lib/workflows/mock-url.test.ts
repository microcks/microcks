import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mockUrlOf, mockUrlPreview, originOf, sampleInputs, mockUrlStatus } from './mock-url.ts';

test('the Mock URL writes the spaces of the title as + like the Mock URLs of APIs', () => {
  assert.equal(mockUrlOf('http://localhost:8080', 'Pastry tasting', '1.0.0', 'tasteThenReprice'), 'http://localhost:8080/workflow/Pastry+tasting/1.0.0/tasteThenReprice');
});

test('the Mock URL encodes the other characters of the title and the version', () => {
  assert.equal(mockUrlOf('', 'Orders & returns', '1.0 beta', 'wf'), '/workflow/Orders+%26+returns/1.0%20beta/wf');
});

test('a run recorded with the origin MOCK_URL was called through the Mock URL, any other run through the UI or API', () => {
  assert.deepEqual(originOf('MOCK_URL'), { kind: 'mock-url' });
  assert.deepEqual(originOf(undefined), { kind: 'api' });
  assert.deepEqual(originOf(null), { kind: 'api' });
});

test('a run recorded with the origin SESSION verifies a session, whose id the run keeps', () => {
  assert.deepEqual(originOf('SESSION', 's1'), { kind: 'session', sessionId: 's1', app: 'the application' });
  assert.deepEqual(originOf('SESSION'), { kind: 'session', sessionId: '', app: 'the application' });
});

test('the sample body of the Mock URL curl keeps the example of an input and gives the others a value of their type', () => {
  const inputs = [
    { name: 'customer', type: 'string' as const, example: 'laurent' },
    { name: 'newPrice', type: 'number' as const },
    { name: 'count', type: 'integer' as const, example: '3' },
    { name: 'gift', type: 'boolean' as const },
    { name: 'note', type: 'string' as const }
  ];
  assert.deepEqual(sampleInputs(inputs), { customer: 'laurent', newPrice: 0, count: 3, gift: false, note: '' });
});

const failedWith = (httpStatus: number) => ({ status: 'FAILURE' as const, steps: [{ status: 'passed', attempts: [{ httpStatus: 200 }] }, { status: 'failed', attempts: [{ httpStatus }] }] }) as never;

test('the Mock URL answers 200 for a passed run, else the error of the failed step, else 502', () => {
  assert.equal(mockUrlStatus({ status: 'SUCCESS', steps: [] }), 200);
  assert.equal(mockUrlStatus(failedWith(400)), 400);
  assert.equal(mockUrlStatus(failedWith(404)), 404);
  assert.equal(mockUrlStatus(failedWith(200)), 502);
  assert.equal(mockUrlStatus({ status: 'FAILURE', steps: [] }), 502);
});

const glanceWorkflow = {
  inputs: [{ name: 'pastry', type: 'string' as const, example: 'Eclair Cafe' }, { name: 'newPrice', type: 'number' as const }],
  outputs: [{ name: 'before', expression: '$steps.readPastry.outputs.price' }, { name: 'after', expression: '$steps.reprice.outputs.price' }]
};

test('the Mock URL preview of the definition posts the inputs of the first scenario and answers the output expressions', () => {
  const preview = mockUrlPreview(glanceWorkflow, [{ id: 'eclair-repriced', inputs: { pastry: 'Eclair Cafe', newPrice: 2.6 } }]);
  assert.deepEqual(preview.request, { pastry: 'Eclair Cafe', newPrice: 2.6 });
  assert.equal(preview.requestFrom, 'inputs of the scenario eclair-repriced');
  assert.deepEqual(preview.response, { before: '$steps.readPastry.outputs.price', after: '$steps.reprice.outputs.price' });
  assert.equal(preview.responseFrom, 'the outputs of the workflow');
});

test('without a scenario the Mock URL preview posts a sample of each input', () => {
  assert.deepEqual(mockUrlPreview(glanceWorkflow, []).request, { pastry: 'Eclair Cafe', newPrice: 0 });
  assert.equal(mockUrlPreview(glanceWorkflow, []).requestFrom, 'sample inputs');
});

test('the Mock URL preview of a passed run shows its inputs and the outputs it answered', () => {
  const run = { number: 3, status: 'SUCCESS' as const, options: { inputs: { pastry: 'Millefeuille', newPrice: 3 } }, outputs: { before: 2.5, after: 3 } };
  const preview = mockUrlPreview(glanceWorkflow, [], run);
  assert.deepEqual(preview.request, { pastry: 'Millefeuille', newPrice: 3 });
  assert.equal(preview.requestFrom, 'inputs of run #3');
  assert.deepEqual(preview.response, { before: 2.5, after: 3 });
  assert.equal(preview.responseFrom, 'outputs of run #3');
});

test('the Mock URL preview of a failed run keeps the output expressions, since the run answered none', () => {
  const run = { number: 4, status: 'FAILURE' as const, options: { inputs: { pastry: 'Nope', newPrice: 1 } }, outputs: {} };
  const preview = mockUrlPreview(glanceWorkflow, [], run);
  assert.deepEqual(preview.response, { before: '$steps.readPastry.outputs.price', after: '$steps.reprice.outputs.price' });
  assert.equal(preview.responseFrom, 'the outputs of the workflow');
});
