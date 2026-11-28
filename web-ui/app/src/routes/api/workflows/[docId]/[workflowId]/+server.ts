import { error, json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { getWorkflowDetail } from '#lib/server/workflows.js';

export const GET = async ({ params, locals }) => {
  const detail = await orBackendError(() => getWorkflowDetail(params.docId, params.workflowId, locals.token));
  if (!detail) error(404, `Workflow "${params.workflowId}" does not exist in document "${params.docId}".`);
  return json(detail);
};

/** Microcks keeps documents as imported: a workflow is changed by editing its file and importing it again. */
export const PUT = () => error(405, 'Microcks keeps Arazzo documents as imported: edit the file and import it again.');
