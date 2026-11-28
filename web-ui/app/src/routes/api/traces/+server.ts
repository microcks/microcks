import { json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { getTopology } from '#lib/server/observe.js';

/** BFF for Live traces: the calls Microcks recorded on its mocks (GET /api/traces); 503 when it is unreachable. */
export const GET = async ({ locals }) => json(await orBackendError(() => getTopology(locals.token)));
