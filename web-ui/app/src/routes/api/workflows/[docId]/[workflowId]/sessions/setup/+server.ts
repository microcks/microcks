import { error, json } from '@sveltejs/kit';
import { orBackendError } from '#lib/server/backend-errors.js';
import { sessionSetupOf } from '#lib/server/workflow-sessions.js';
import { getWorkflowDetail } from '#lib/server/workflows.js';

// What the session builder offers for each step: the mock to call and the examples the step can be made to fail with.
export const GET = async ({ params, locals }) =>
  orBackendError(async () => {
    const detail = await getWorkflowDetail(params.docId, params.workflowId, locals.token);
    if (!detail) error(404, `Workflow "${params.workflowId}" does not exist in document "${params.docId}".`);
    return json(await sessionSetupOf(detail.document, detail.workflow, locals.token));
  });
