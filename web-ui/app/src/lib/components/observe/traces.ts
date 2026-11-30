import type { Protocol } from '#lib/types.js';

/** Which way a mock call went: a REST call, an MCP tool call or an event. */
export type TraceKind = 'REST' | 'MCP' | 'EVENT';

/** Something Microcks did while answering a call: an event of its spans. */
export interface TraceEvent {
  /** When, as an ISO date: shown in the viewer's time zone. */
  at: string;
  text: string;
}

/** One mock call, as shown in Live traces: what Microcks recorded in the spans of the call. */
export interface TraceCall {
  seq: number;
  callId: string;
  /** W3C ids of the call, as recorded by Microcks. */
  traceId: string;
  spanId: string;
  at: string;
  serviceId: string;
  serviceName: string;
  protocol: Protocol;
  method: string;
  path: string;
  status: number;
  ms: number;
  exampleName?: string;
  operationId?: string;
  /** W3C baggage when the call belongs to an Arazzo run. */
  baggage?: string;
  workflowRun?: number;
  workflowName?: string;
  kind: TraceKind;
  clientId: string;
  clientName: string;
  clientIp: string;
  endpointId: string;
  endpointLabel: string;
  dispatcher: string;
  criteria: string;
  exampleId: string;
  mcpTool?: string;
  /** Verification session header (`x-microcks-session`). */
  sessionId?: string;
  rawRequest: string;
  rawResponse: string;
  /** The events of the spans of the call, in order. */
  events: TraceEvent[];
}

export interface TopologyClient {
  id: string;
  label: string;
  ip: string;
  detail: string;
  kind: 'REST' | 'MCP' | 'MIXED' | 'ARAZZO';
}

export interface TopologyEndpoint {
  id: string;
  serviceId: string;
  method: string;
  label: string;
  detail: string;
  dispatcher: string;
  kinds: TraceKind[];
}

export interface TopologyExample {
  id: string;
  label: string;
  detail: string;
  /** `200`, `400` or `msg`. */
  code: string;
  ok: boolean;
}

export interface TopologyEdge {
  id: string;
  from: string;
  to: string;
  kind?: TraceKind;
  /** Calls Microcks recorded when the page opens. */
  base: number;
}

export interface TraceTopology {
  clients: TopologyClient[];
  endpoints: TopologyEndpoint[];
  examples: TopologyExample[];
  clientEdges: TopologyEdge[];
  exampleEdges: TopologyEdge[];
  history: TraceCall[];
}

export interface TraceFilter {
  serviceId?: string;
  kind?: TraceKind;
  status?: 'ok' | 'error';
  workflowOnly?: boolean;
  runId?: string;
}

export interface FlowCounts {
  clientEdge: Record<string, number>;
  exampleEdge: Record<string, number>;
}

/** Value of `?run=`: a run id, or the whole W3C baggage string copied from a run page. */
export function parseRunParam(value: string | null | undefined): string | undefined {
  if (!value) return undefined;
  let trimmed = value.trim();
  try {
    trimmed = decodeURIComponent(trimmed);
  } catch {
    return undefined;
  }
  const id = /microcks-workflow-run=([^,;\s]+)/.exec(trimmed)?.[1] ?? trimmed;
  return /^[A-Za-z0-9_-]+$/.test(id) ? id : undefined;
}

export const workflowRunId = (c: Pick<TraceCall, 'baggage'>) =>
  c.baggage ? /microcks-workflow-run=([^,;\s]+)/.exec(c.baggage)?.[1] : undefined;
export const workflowStep = (c: Pick<TraceCall, 'baggage'>) =>
  c.baggage ? /microcks-workflow-step=([^,;\s]+)/.exec(c.baggage)?.[1] : undefined;
export const workflowIdOf = (c: Pick<TraceCall, 'baggage'>) =>
  c.baggage ? /microcks-workflow-id=([^,;\s]+)/.exec(c.baggage)?.[1] : undefined;
export const workflowAttempt = (c: Pick<TraceCall, 'baggage'>) =>
  c.baggage ? /microcks-workflow-attempt=(\d+)/.exec(c.baggage)?.[1] : undefined;

export function workflowCallTitle(c: TraceCall): string {
  const run = c.workflowRun !== undefined ? `#${c.workflowRun}` : (workflowRunId(c) ?? '').slice(0, 8);
  return `From workflow ${c.workflowName ?? workflowIdOf(c) ?? ''} · run ${run} · step ${workflowStep(c) ?? ''} · attempt ${workflowAttempt(c) ?? '1'}`;
}

export function matchesTraceFilter(call: TraceCall, f: TraceFilter): boolean {
  if (f.serviceId && call.serviceId !== f.serviceId) return false;
  if (f.kind && call.kind !== f.kind) return false;
  if (f.status === 'ok' && call.status >= 400) return false;
  if (f.status === 'error' && call.status < 400) return false;
  if (f.workflowOnly && !call.baggage && !call.sessionId) return false;
  if (f.runId && workflowRunId(call) !== f.runId) return false;
  return true;
}

export const isMiss = (call: Pick<TraceCall, 'status'>) => call.status >= 400;

/** Words for the status column: never only a colour. */
export function statusLabel(call: Pick<TraceCall, 'status' | 'kind'>): string {
  if (call.kind === 'EVENT') return 'delivered';
  if (call.status === 200) return '200 OK';
  if (call.status === 400) return '400 Bad Request';
  return String(call.status);
}

/** The time of a call in the viewer's own time zone, to the millisecond ("23:54:17.720"). */
export function clockTime(iso: string): string {
  const d = new Date(iso);
  const two = (n: number, w = 2) => String(n).padStart(w, '0');
  return `${two(d.getHours())}:${two(d.getMinutes())}:${two(d.getSeconds())}.${two(d.getMilliseconds(), 3)}`;
}

/** Span events of a call (what Microcks did), in order. */
export function traceEvents(call: Pick<TraceCall, 'events'>): TraceEvent[] {
  return call.events;
}

/** Base counts of the topology plus the calls streamed since the page opened. */
export function flowCounts(topology: TraceTopology, streamed: readonly TraceCall[]): FlowCounts {
  const clientEdge: Record<string, number> = {};
  const exampleEdge: Record<string, number> = {};
  for (const e of topology.clientEdges) clientEdge[`${e.from}>${e.to}`] = e.base;
  for (const e of topology.exampleEdges) exampleEdge[`${e.from}>${e.to}`] = e.base;
  for (const c of streamed) {
    const k1 = `${c.clientId}>${c.endpointId}`;
    const k2 = `${c.endpointId}>${c.exampleId}`;
    clientEdge[k1] = (clientEdge[k1] ?? 0) + 1;
    exampleEdge[k2] = (exampleEdge[k2] ?? 0) + 1;
  }
  return { clientEdge, exampleEdge };
}

/** The path of a REST call without the mock base: the resource part of the URL, query included. */
export function shortPath(c: Pick<TraceCall, 'path' | 'endpointLabel'>): string {
  const prefix = c.endpointLabel.split('{')[0].replace(/\/$/, '');
  const at = prefix ? c.path.lastIndexOf(prefix) : -1;
  return at >= 0 ? c.path.slice(at) : c.path;
}
