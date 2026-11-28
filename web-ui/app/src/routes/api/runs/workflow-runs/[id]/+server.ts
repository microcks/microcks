import { error, json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { getWorkflowRunPayload } from '#lib/server/runs-workflow.js';

// A run from Microcks (GET /api/workflows/runs/{id}), with its workflow and document.
export const GET = async ({ params, locals }) => {
  const payload = await orBackendError(() => getWorkflowRunPayload(params.id, locals.token));
  if (!payload) error(404, `No workflow run "${params.id}".`);
  return json(payload);
};
