import { callsOfSpans, topologyOf, type ServiceLookup, type SpanInput } from '#lib/components/observe/span-mapping.js';
import type { TraceCall, TraceTopology } from '#lib/components/observe/traces.js';
import { fetchTraceIds, fetchTraceSpans, openTraceStream } from './backend';
import { listServices, refreshServices } from './store';

/*
 * Live traces BFF: the calls Microcks recorded on its mocks (GET /api/traces, the spans of each trace) and the ones it
 * records from now on (GET /api/traces/operations/stream). Nothing is generated: no call, no trace.
 */

/** How many of the most recent traces the page opens with (Microcks keeps up to 500). */
export const HISTORY_LENGTH = 60;

let seq = 0;

/** Finds the service of the catalogue a call answered for, by name and version. */
function serviceLookup(): ServiceLookup {
  const services = listServices();
  return (name, version) => {
    const s = services.find((x) => x.name === name && x.version === version);
    return s ? { id: s.id, protocol: s.protocol } : undefined;
  };
}

/** The recent calls and the graph they draw; empty when Microcks recorded none. */
export async function getTopology(token?: string): Promise<TraceTopology> {
  await refreshServices(token);
  const ids = (await fetchTraceIds(token)).slice(-HISTORY_LENGTH);
  const traces = await Promise.all(ids.map((id) => fetchTraceSpans(id, token)));
  const lookup = serviceLookup();
  // A workflow run keeps all its calls in one trace: each mock call is one call of the list.
  const calls = traces.flatMap((spans) => (spans ? callsOfSpans(spans as SpanInput[], () => ++seq, lookup) : []));
  return topologyOf(calls);
}

/**
 * Connects to the trace stream of Microcks (throws a BackendError when it is unreachable), then gives the calls it
 * records from now on, as they come: each `trace` event carries the spans of one call. Ends when `signal` aborts or
 * Microcks closes the stream.
 */
export async function openTraceCalls(token: string | undefined, signal: AbortSignal): Promise<AsyncGenerator<TraceCall>> {
  return callsOf(await openTraceStream(token, signal));
}

async function* callsOf(body: ReadableStream<Uint8Array>): AsyncGenerator<TraceCall> {
  // Microcks sends the whole trace each time one of its spans ends: a call is given once.
  const given = new Set<string>();
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) return;
      buffer += decoder.decode(value, { stream: true });
      let end: number;
      while ((end = buffer.search(/\r?\n\r?\n/)) >= 0) {
        const block = buffer.slice(0, end);
        buffer = buffer.slice(end).replace(/^\r?\n\r?\n/, '');
        const lines = block.split(/\r?\n/);
        const event = lines.find((l) => l.startsWith('event:'))?.slice(6).trim();
        const data = lines.filter((l) => l.startsWith('data:')).map((l) => l.slice(5).trimStart()).join('\n');
        if (event !== 'trace' || !data) continue;
        let spans: SpanInput[];
        try {
          spans = JSON.parse(data) as SpanInput[];
        } catch {
          continue;
        }
        for (const call of callsOfSpans(spans, () => ++seq, serviceLookup())) {
          if (given.has(call.callId)) continue;
          given.add(call.callId);
          yield call;
        }
      }
    }
  } finally {
    reader.releaseLock();
  }
}
