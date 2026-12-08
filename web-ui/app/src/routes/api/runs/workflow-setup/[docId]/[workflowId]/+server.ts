import { error, json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { getRunSetup } from '#lib/server/runs-workflow.js';

// Run form payload: the workflow from Microcks (`/api/workflows`), with its examples, linked APIs and secrets.
export const GET = async ({ params, locals }) => {
  const setup = await orBackendError(() => getRunSetup(params.docId, params.workflowId, locals.token));
  if (!setup) error(404, `Workflow "${params.workflowId}" does not exist in document "${params.docId}".`);
  return json(setup);
};
