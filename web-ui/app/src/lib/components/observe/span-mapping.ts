import type { Protocol } from '#lib/types.js';
import type { TopologyClient, TopologyEdge, TopologyEndpoint, TopologyExample, TraceCall, TraceEvent, TraceTopology } from './traces.ts';

/*
 * Pure mapping of the spans Microcks records for each mock call (GET /api/traces/{id}/spans) to the calls and the
 * topology Live traces draws. Nothing is invented: a value Microcks does not record stays empty.
 */

/** A span as Microcks stores it (OpenTelemetry SpanData, the fields read here). */
export interface SpanInput {
  name: string;
  kind: string;
  spanContext: { traceId: string; spanId: string };
  parentSpanContext?: { spanId: string };
  startEpochNanos: number;
  endEpochNanos: number;
  attributes: Record<string, unknown>;
  events?: { name: string; epochNanos: number; attributes?: { data?: unknown[] } }[];
}

/** The service of the catalogue a call answered for, found by name and version. */
export type ServiceLookup = (name: string, version: string) => { id: string; protocol: Protocol } | undefined;

const str = (v: unknown): string | undefined => (v === undefined || v === null || v === 'null' ? undefined : String(v));

/** The attributes of a span event: Microcks serialises them as a flat list alternating a key and its value. */
export function eventAttributes(event: { attributes?: { data?: unknown[] } }): Record<string, unknown> {
  const data = event.attributes?.data ?? [];
  const out: Record<string, unknown> = {};
  for (let i = 0; i + 1 < data.length; i += 2) {
    const key = data[i] as { key?: string } | null;
    if (key && typeof key.key === 'string') out[key.key] = data[i + 1];
  }
  return out;
}

const iso = (nanos: number) => new Date(Math.floor(nanos / 1e6)).toISOString();

/** What an event says, in the words of the call detail. */
function eventText(name: string, a: Record<string, unknown>): string {
  switch (name) {
    case 'invocation_received':
      return `invocation received · ${str(a['http.method']) ?? ''} ${str(a['uri.full']) ?? ''}`.trim();
    case 'dispatch_criteria_computed':
      return `dispatcher ${str(a['dispatcher']) ?? 'none'} · criteria ${str(a['dispatch.criteria']) ?? 'none'}`;
    case 'dispatcher_selected':
      return `dispatcher selected · ${str(a['dispatcher']) ?? 'none'}${str(a['dispatcher.rules']) ? ` · rules ${str(a['dispatcher.rules'])}` : ''}`;
    case 'response_lookup_completed':
      return a['response.found'] === true ? `response found · ${str(a['response.name']) ?? ''}` : 'no response found for criteria';
    case 'delay_configured':
      return `delay · ${str(a['delay.strategy']) ?? 'N/A'}${Number(a['delay.value']) > 0 ? ` ${a['delay.value']} ms` : ''}`;
    case 'response_selected':
      return `response selected · ${str(a['response.name']) ?? 'none'}${a['response.status'] !== undefined ? ` · ${a['response.status']}` : ''}`;
    default:
      return str(a['message']) ?? name.replace(/_/g, ' ');
  }
}

/** The first value of an event attribute over the spans of a call. */
function firstOf(events: { name: string; a: Record<string, unknown> }[], name: string, key: string): unknown {
  return events.find((e) => e.name === name && e.a[key] !== undefined)?.a[key];
}

/** The name a client is shown with: the workflow that made the call, else its user agent. */
function clientNameOf(attrs: Record<string, unknown>): string {
  const via = str(attrs['workflow.via']);
  if (via) return `Arazzo ${via}`;
  const agent = str(attrs['user_agent.original']);
  return agent ? agent.split(' ')[0]!.split('/')[0]! : 'unknown client';
}

/** The server spans of the mocks a trace holds: one per call (a workflow run puts all its calls in one trace). */
const mockServerSpans = (spans: readonly SpanInput[]) => spans.filter((s) => s.kind === 'SERVER' && s.attributes['service.name'] !== undefined);

/** The span and the spans below it, following the parent of each span. */
function subtreeOf(root: SpanInput, spans: readonly SpanInput[]): SpanInput[] {
  const children = new Map<string, SpanInput[]>();
  for (const s of spans) {
    const parent = s.parentSpanContext?.spanId;
    if (parent) children.set(parent, [...(children.get(parent) ?? []), s]);
  }
  const out: SpanInput[] = [];
  const visit = (s: SpanInput) => {
    out.push(s);
    for (const c of children.get(s.spanContext.spanId) ?? []) visit(c);
  };
  visit(root);
  return out;
}

/**
 * The mock calls a trace records, one per server span of a mock (it carries the service, the operation and the HTTP
 * exchange) with the events of that span and of the spans below it; none when the trace has no mock server span.
 */
export function callsOfSpans(spans: readonly SpanInput[], nextSeq: () => number, lookup: ServiceLookup): TraceCall[] {
  const servers = mockServerSpans(spans);
  // A trace of one call: every span belongs to it, even those recorded without their parent.
  return servers.map((server) => callOf(server, servers.length === 1 ? spans : subtreeOf(server, spans), nextSeq(), lookup));
}

/** The call of a trace holding one mock call; undefined when it holds none. */
export function callOfSpans(spans: readonly SpanInput[], seq: number, lookup: ServiceLookup): TraceCall | undefined {
  return callsOfSpans(spans, () => seq, lookup)[0];
}

function callOf(server: SpanInput, spans: readonly SpanInput[], seq: number, lookup: ServiceLookup): TraceCall {
  const a = server.attributes;
  const events = spans
    .flatMap((s) => (s.events ?? []).map((e) => ({ name: e.name, at: e.epochNanos, a: eventAttributes(e) })))
    .sort((x, y) => x.at - y.at);

  const serviceName = str(a['service.name']) ?? '';
  const serviceVersion = str(a['service.version']) ?? '';
  const service = lookup(serviceName, serviceVersion);
  const operation = str(a['operation.name']) ?? `${str(a['http.request.method']) ?? ''} ${str(a['url.path']) ?? ''}`.trim();
  const method = str(a['http.request.method']) ?? str(a['operation.method']) ?? operation.split(' ')[0] ?? '';
  const endpointLabel = operation.startsWith(`${method} `) ? operation.slice(method.length + 1) : operation;
  const serviceId = service?.id ?? `${serviceName}:${serviceVersion}`;
  const endpointId = `${serviceId}|${operation}`;
  const found = firstOf(events, 'response_lookup_completed', 'response.found');
  const exampleName = found === false ? undefined : str(firstOf(events, 'response_selected', 'response.name') ?? firstOf(events, 'response_lookup_completed', 'response.name'));
  const status = Number(a['http.response.status_code'] ?? firstOf(events, 'response_selected', 'response.status') ?? 0);
  const ip = str(a['client.address']) ?? str(firstOf(events, 'invocation_received', 'client.address')) ?? '';
  const clientName = clientNameOf(a);
  const dispatcher = str(firstOf(events, 'dispatcher_selected', 'dispatcher') ?? firstOf(events, 'dispatch_criteria_computed', 'dispatcher')) ?? 'none';
  const rules = str(firstOf(events, 'dispatcher_selected', 'dispatcher.rules'));
  const runId = str(a['workflow.run.id']);
  const body = str(firstOf(events, 'invocation_received', 'body.content'));
  const mediaType = str(firstOf(events, 'response_selected', 'response.mediaType'));
  const route = str(a['http.route']) ?? '';

  const traceEvents: TraceEvent[] = events.map((e) => ({ at: iso(e.at), text: eventText(e.name, e.a) }));
  return {
    seq,
    callId: `call-${server.spanContext.spanId}`,
    traceId: server.spanContext.traceId,
    spanId: server.spanContext.spanId,
    at: iso(server.startEpochNanos),
    serviceId,
    serviceName: `${serviceName} ${serviceVersion}`.trim(),
    protocol: service?.protocol ?? 'REST',
    method,
    path: str(a['url.path']) ?? '',
    status,
    ms: Math.round((server.endEpochNanos - server.startEpochNanos) / 1e6),
    exampleName,
    operationId: operation,
    ...(runId
      ? {
          baggage: `microcks-workflow-run=${runId},microcks-workflow-id=${str(a['workflow.id']) ?? ''},microcks-workflow-step=${str(a['workflow.step.id']) ?? ''},microcks-workflow-attempt=${str(a['workflow.attempt']) ?? '1'}`,
          workflowName: str(a['workflow.id'])
        }
      : {}),
    kind: route.startsWith('/mcp') ? 'MCP' : 'REST',
    clientId: `client|${ip}|${clientName}`,
    clientName,
    clientIp: ip,
    endpointId,
    endpointLabel,
    dispatcher: rules ? `${dispatcher} · ${rules}` : dispatcher,
    criteria: str(firstOf(events, 'dispatch_criteria_computed', 'dispatch.criteria')) ?? 'none',
    exampleId: `${endpointId}|${exampleName ?? 'none'}`,
    rawRequest: `${method} ${str(firstOf(events, 'invocation_received', 'uri.full')) ?? str(a['url.path']) ?? ''}${body && body !== 'empty' ? `\n\n${body}` : ''}`,
    rawResponse: `${status}${mediaType ? ` · ${mediaType}` : ''}\n${exampleName ? `example ${exampleName}` : 'no example matched the dispatch criteria'}`,
    events: traceEvents
  };
}

/** How many calls go from one node to another, keyed by both ends. */
function countEdges(calls: readonly TraceCall[], ends: (c: TraceCall) => [string, string]): Map<string, { from: string; to: string; base: number }> {
  const out = new Map<string, { from: string; to: string; base: number }>();
  for (const c of calls) {
    const [from, to] = ends(c);
    const id = `${from}>${to}`;
    const edge = out.get(id) ?? { from, to, base: 0 };
    edge.base += 1;
    out.set(id, edge);
  }
  return out;
}

/** The graph of who called which operation and which example answered, counted over the given calls. */
export function topologyOf(calls: readonly TraceCall[]): TraceTopology {
  const clients = new Map<string, TopologyClient>();
  const endpoints = new Map<string, TopologyEndpoint>();
  const examples = new Map<string, TopologyExample>();
  for (const c of calls) {
    const previous = clients.get(c.clientId)?.kind;
    const own: TopologyClient['kind'] = c.baggage ? 'ARAZZO' : c.kind === 'MCP' ? 'MCP' : 'REST';
    clients.set(c.clientId, {
      id: c.clientId,
      label: c.clientName,
      ip: c.clientIp,
      detail: c.clientIp,
      kind: previous === undefined || previous === own ? own : 'MIXED'
    });
    const endpoint = endpoints.get(c.endpointId);
    endpoints.set(c.endpointId, {
      id: c.endpointId,
      serviceId: c.serviceId,
      method: c.method,
      label: c.endpointLabel,
      detail: c.serviceName,
      dispatcher: c.dispatcher,
      kinds: [...new Set([...(endpoint?.kinds ?? []), c.kind])]
    });
    if (!examples.has(c.exampleId)) {
      examples.set(c.exampleId, {
        id: c.exampleId,
        label: c.exampleName ?? 'no example',
        detail: `${c.method} ${c.endpointLabel}`,
        code: String(c.status),
        ok: c.status < 400 && c.exampleName !== undefined
      });
    }
  }
  const edges = (counts: Map<string, { from: string; to: string; base: number }>, kindOf?: (from: string) => TopologyEdge['kind']): TopologyEdge[] =>
    [...counts].map(([id, e]) => ({ id, ...e, ...(kindOf ? { kind: kindOf(e.from) } : {}) }));
  const clientKind = (id: string) => (clients.get(id)?.kind === 'MCP' ? 'MCP' : 'REST') as TopologyEdge['kind'];
  return {
    clients: [...clients.values()],
    endpoints: [...endpoints.values()],
    examples: [...examples.values()],
    clientEdges: edges(countEdges(calls, (c) => [c.clientId, c.endpointId]), clientKind),
    exampleEdges: edges(countEdges(calls, (c) => [c.endpointId, c.exampleId])),
    history: [...calls].sort((x, y) => y.at.localeCompare(x.at) || y.seq - x.seq)
  };
}
