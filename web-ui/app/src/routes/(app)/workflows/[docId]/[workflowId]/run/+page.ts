import type { RunSetupPayload } from '#lib/runs-workflow.js';

export const ssr = false;

export const load = async ({ fetch, params, url }) => {
  const res = await fetch(`/api/runs/workflow-setup/${encodeURIComponent(params.docId)}/${encodeURIComponent(params.workflowId)}`);
  if (!res.ok) {
    return {
      setup: undefined as RunSetupPayload | undefined,
      status: res.status,
      error:
        res.status === 404
          ? `No workflow ${params.workflowId} in document ${params.docId}.`
          : res.status === 503
            ? 'Microcks is unreachable: the workflow could not be loaded.'
            : `The workflow could not be loaded (${res.status}).`,
      example: undefined as string | undefined,
      key: ''
    };
  }
  const setup: RunSetupPayload = await res.json();
  const example = url.searchParams.get('scenario') ?? url.searchParams.get('example') ?? undefined;
  return { setup, status: res.status, error: undefined as string | undefined, example, key: `${params.docId}/${params.workflowId}/${example ?? ''}` };
};
