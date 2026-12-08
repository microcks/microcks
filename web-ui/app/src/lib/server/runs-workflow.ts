import { defaultsFor, type FieldError, type LinkedService, type RunSetupPayload, type StartRunInput, type WorkflowRunPayload } from '#lib/runs-workflow.js';
import { cachedSecrets } from './admin';
import { getService } from './store';
import { getWorkflowDetail, listWorkflowsPayload } from './workflows';
import { getRealRunPayload, startRealRun } from './workflow-runs';

/*
 * Workflow runs BFF. Runs are launched on Microcks (POST /api/workflows/documents/{id}/workflows/{wf}/runs), executed by
 * the Arazzo minion and read back from GET /api/workflows/runs/{id}.
 */

/** Run form payload of a workflow Microcks holds; undefined when the document or the workflow is unknown. */
export async function getRunSetup(docId: string, workflowId: string, token?: string): Promise<RunSetupPayload | undefined> {
  const detail = await getWorkflowDetail(docId, workflowId, token);
  if (!detail) return undefined;
  const { workflow, document, examples } = detail;
  const services: Record<string, LinkedService> = {};
  for (const src of document.sources) {
    if (src.link.status !== 'linked') continue;
    const s = getService(src.link.serviceId);
    if (s) services[src.name] = { id: s.id, name: s.name, version: s.version, protocol: s.protocol as LinkedService['protocol'] };
  }
  const secrets = cachedSecrets().map((s) => ({ id: s.id, name: s.name }));
  const all = await listWorkflowsPayload(token);
  return {
    document,
    workflow,
    workflows: all.workflows,
    documents: all.documents,
    examples,
    secrets,
    defaults: defaultsFor(workflow),
    services
  };
}

export type StartResult = { runId: string } | { status: 404 | 422; error: string; errors?: FieldError[] };

export async function startWorkflowRun(input: StartRunInput, token?: string): Promise<StartResult> {
  const detail = await getWorkflowDetail(input.documentId, input.workflowId, token);
  if (!detail) return { status: 404, error: `Workflow "${input.workflowId}" does not exist in document "${input.documentId}".` };
  return startRealRun(input, detail.workflow, token);
}

export async function getWorkflowRunPayload(runId: string, token?: string): Promise<WorkflowRunPayload | undefined> {
  return getRealRunPayload(runId, (docId, workflowId) => getWorkflowDetail(docId, workflowId, token), token);
}
