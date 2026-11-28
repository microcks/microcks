import { json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { listWorkflowsPayload } from '#lib/server/workflows.js';

/** Arazzo documents and workflows from Microcks (`/api/workflows/documents`); 503 when it is unreachable. */
export const GET = async ({ locals }) => json(await orBackendError(() => listWorkflowsPayload(locals.token)));
