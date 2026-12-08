import assert from 'node:assert/strict';
import { test } from 'node:test';
import { callOfSpans, callsOfSpans, eventAttributes, topologyOf, type SpanInput } from './span-mapping.ts';

const T0 = 1.795904201763e18;
const attr = (key: string, type = 'STRING') => ({ type, key, keyUtf8: '' });
const event = (name: string, at: number, pairs: [string, unknown][]) => ({
  name,
  epochNanos: at,
  attributes: { data: pairs.flatMap(([k, v]) => [attr(k), v]) }
});

/** The three spans Microcks records for a mock call, as GET /api/traces/{id}/spans gives them. */
function spansOf(traceId: string, opts: { found?: boolean; status?: number; workflow?: boolean; agent?: string } = {}): SpanInput[] {
  const found = opts.found ?? true;
  return [
    {
      name: 'computeDispatchCriteria',
      kind: 'INTERNAL',
      spanContext: { traceId, spanId: 'a1' },
      startEpochNanos: T0 + 1_000,
      endEpochNanos: T0 + 2_000,
      attributes: { 'explain-trace': true },
      events: [event('dispatch_criteria_computed', T0 + 1_500, [['dispatch.criteria', '/name=Eclair Cafe'], ['dispatcher', 'URI_PARTS']])]
    },
    {
      name: 'processInvocation',
      kind: 'INTERNAL',
      spanContext: { traceId, spanId: 'a2' },
      startEpochNanos: T0 + 2_000,
      endEpochNanos: T0 + 3_000,
      attributes: {},
      events: [
        event('dispatcher_selected', T0 + 2_100, [['dispatcher', 'URI_PARTS'], ['dispatcher.rules', 'name']]),
        event('response_lookup_completed', T0 + 2_200, [['response.found', found], ['response.name', found ? 'Eclair Cafe' : 'null']]),
        ...(found ? [event('response_selected', T0 + 2_300, [['response.name', 'Eclair Cafe'], ['response.status', 200], ['response.mediaType', 'application/json']])] : [])
      ]
    },
    {
      name: 'GET /rest/{service}/{version}{path:(/.*)?}',
      kind: 'SERVER',
      spanContext: { traceId, spanId: 'a3' },
      startEpochNanos: T0,
      endEpochNanos: T0 + 5_000_000,
      attributes: {
        'service.name': 'API Pastry - 2.0',
        'service.version': '2.0.0',
        'operation.name': 'GET /pastry/{name}',
        'http.request.method': 'GET',
        'http.response.status_code': opts.status ?? 200,
        'http.route': '/rest/{service}/{version}{path:(/.*)?}',
        'url.path': '/rest/API+Pastry+-+2.0/2.0.0/pastry/Eclair Cafe',
        'client.address': '127.0.0.1',
        'user_agent.original': opts.agent ?? 'curl/8.7.1',
        ...(opts.workflow
          ? { 'workflow.run.id': '6b0b52d4d85048cd0aa02680', 'workflow.id': 'readThenReprice', 'workflow.step.id': 'readPastry', 'workflow.attempt': 1, 'workflow.via': 'run' }
          : {})
      },
      events: [event('invocation_received', T0 + 500, [['http.method', 'GET'], ['uri.full', 'http://localhost:8080/rest/API+Pastry+-+2.0/2.0.0/pastry/Eclair%20Cafe'], ['body.content', 'empty']])]
    }
  ];
}

const lookup = (name: string, version: string) => (name === 'API Pastry - 2.0' && version === '2.0.0' ? { id: 'svc-pastry', protocol: 'REST' as const } : undefined);

test('the attributes of a span event are read from its flat key/value list', () => {
  assert.deepEqual(eventAttributes(event('x', 0, [['a', 1], ['b', 'two']])), { a: 1, b: 'two' });
  assert.deepEqual(eventAttributes({}), {});
});

test('a mock call is read from the server span and the events Microcks recorded', () => {
  const call = callOfSpans(spansOf('t1'), 1, lookup);
  assert.ok(call);
  assert.equal(call.traceId, 't1');
  assert.equal(call.serviceId, 'svc-pastry');
  assert.equal(call.serviceName, 'API Pastry - 2.0 2.0.0');
  assert.equal(call.method, 'GET');
  assert.equal(call.endpointLabel, '/pastry/{name}');
  assert.equal(call.status, 200);
  assert.equal(call.ms, 5);
  assert.equal(call.exampleName, 'Eclair Cafe');
  assert.equal(call.dispatcher, 'URI_PARTS · name');
  assert.equal(call.criteria, '/name=Eclair Cafe');
  assert.equal(call.clientName, 'curl');
  assert.equal(call.baggage, undefined);
  assert.deepEqual(
    call.events.map((e) => e.text),
    [
      'invocation received · GET http://localhost:8080/rest/API+Pastry+-+2.0/2.0.0/pastry/Eclair%20Cafe',
      'dispatcher URI_PARTS · criteria /name=Eclair Cafe',
      'dispatcher selected · URI_PARTS · rules name',
      'response found · Eclair Cafe',
      'response selected · Eclair Cafe · 200'
    ]
  );
});

test('a call made by a workflow run carries its run, workflow, step and attempt', () => {
  const call = callOfSpans(spansOf('t2', { workflow: true, agent: 'Java-http-client/25' }), 2, lookup)!;
  assert.equal(call.baggage, 'microcks-workflow-run=6b0b52d4d85048cd0aa02680,microcks-workflow-id=readThenReprice,microcks-workflow-step=readPastry,microcks-workflow-attempt=1');
  assert.equal(call.workflowName, 'readThenReprice');
  assert.equal(call.clientName, 'Arazzo run');
});

test('a call no example answers has no example name and says so', () => {
  const call = callOfSpans(spansOf('t3', { found: false, status: 400 }), 3, lookup)!;
  assert.equal(call.exampleName, undefined);
  assert.equal(call.status, 400);
  assert.match(call.rawResponse, /no example matched/);
  assert.ok(call.events.some((e) => e.text === 'no response found for criteria'));
});

test('a trace without a mock server span is not a call', () => {
  assert.equal(callOfSpans(spansOf('t4').filter((s) => s.kind !== 'SERVER'), 4, lookup), undefined);
});

test('a service Microcks does not list keeps its name and version as id', () => {
  assert.equal(callOfSpans(spansOf('t5'), 5, () => undefined)!.serviceId, 'API Pastry - 2.0:2.0.0');
});

test('the topology counts who called which operation and which example answered, newest call first', () => {
  const calls = [
    callOfSpans(spansOf('t1'), 1, lookup)!,
    callOfSpans(spansOf('t2', { workflow: true, agent: 'Java-http-client/25' }), 2, lookup)!,
    callOfSpans(spansOf('t3', { found: false, status: 400 }), 3, lookup)!
  ];
  const topology = topologyOf(calls);
  assert.deepEqual(topology.clients.map((c) => [c.label, c.kind]), [['curl', 'REST'], ['Arazzo run', 'ARAZZO']]);
  assert.equal(topology.endpoints.length, 1);
  assert.deepEqual(topology.examples.map((e) => [e.label, e.ok]), [['Eclair Cafe', true], ['no example', false]]);
  assert.deepEqual(topology.clientEdges.map((e) => e.base), [2, 1]);
  assert.deepEqual(topology.exampleEdges.map((e) => e.base), [2, 1]);
  assert.equal(topology.history.length, 3);
  assert.equal(topologyOf([]).clients.length, 0);
});

/** The spans of one call placed under a parent span, with their own ids: a workflow run puts its calls in one trace. */
function callUnder(parent: string, prefix: string, opts: { found?: boolean; status?: number } = {}): SpanInput[] {
  const [criteria, process, server] = spansOf('run', { ...opts, workflow: true });
  const id = (s: SpanInput, suffix: string) => ({ ...s, spanContext: { traceId: 'run', spanId: `${prefix}-${suffix}` } });
  return [
    { ...id(criteria!, 'criteria'), parentSpanContext: { spanId: `${prefix}-process` } },
    { ...id(process!, 'process'), parentSpanContext: { spanId: `${prefix}-server` } },
    { ...id(server!, 'server'), parentSpanContext: { spanId: parent } }
  ];
}

test('a trace holding several mock calls (a workflow run) gives one call each, with its own events', () => {
  const run: SpanInput = { name: 'POST /api/runs', kind: 'SERVER', spanContext: { traceId: 'run', spanId: 'minion' }, startEpochNanos: T0, endEpochNanos: T0 + 1, attributes: {} };
  let seq = 0;
  const calls = callsOfSpans([run, ...callUnder('minion', 'a'), ...callUnder('minion', 'b', { found: false, status: 400 })], () => ++seq, lookup);
  assert.deepEqual(calls.map((c) => [c.callId, c.status, c.exampleName]), [['call-a-server', 200, 'Eclair Cafe'], ['call-b-server', 400, undefined]]);
  assert.equal(calls[0]!.events.filter((e) => e.text.startsWith('response found')).length, 1);
  assert.equal(calls[1]!.events.some((e) => e.text.startsWith('response found')), false);
  assert.deepEqual(calls.map((c) => c.traceId), ['run', 'run']);
});
