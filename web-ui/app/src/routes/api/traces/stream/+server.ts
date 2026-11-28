import { orBackendError } from '#lib/server/backend-errors.js';
import { openTraceCalls } from '#lib/server/observe.js';

/**
 * Server-sent events: one `call` event for each call Microcks records on its mocks, relayed from
 * GET /api/traces/operations/stream as it happens; 503 when Microcks is unreachable.
 */
export const GET = async ({ request, locals }) => {
  const upstream = new AbortController();
  request.signal.addEventListener('abort', () => upstream.abort());
  const calls = await orBackendError(() => openTraceCalls(locals.token, upstream.signal));
  const encoder = new TextEncoder();
  const stream = new ReadableStream<Uint8Array>({
    async start(controller) {
      controller.enqueue(encoder.encode('retry: 3000\n\n'));
      try {
        for await (const call of calls) controller.enqueue(encoder.encode(`event: call\ndata: ${JSON.stringify(call)}\n\n`));
      } catch {
        // Microcks closed the stream or the client left: the browser reconnects on its own.
      }
      try {
        controller.close();
      } catch {
        // already closed
      }
    },
    cancel() {
      upstream.abort();
    }
  });
  return new Response(stream, { headers: { 'content-type': 'text/event-stream', 'cache-control': 'no-cache', connection: 'keep-alive' } });
};
