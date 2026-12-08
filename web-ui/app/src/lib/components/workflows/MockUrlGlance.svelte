<script lang="ts">
  import { Button, MethodTag } from '@microcks/deep-ink';
  import { isAvailable } from '#lib/workflows/availability.js';
  import { mockUrlPreview } from '#lib/workflows/mock-url.js';
  import type { Workflow, WorkflowExample, WorkflowRun } from '#lib/workflows/types.js';

  /*
   * The Mock URL in the first view of a workflow: one POST of the inputs answers the outputs, so the reader sees at once
   * what the workflow renders. The Mock URL tab holds the curl and every possible answer.
   */
  interface Props {
    workflow: Workflow;
    scenarios: WorkflowExample[];
    run?: WorkflowRun;
    ondetails: () => void;
  }

  let { workflow, scenarios, run, ondetails }: Props = $props();

  const preview = $derived(mockUrlPreview(workflow, scenarios, run));
  let copied = $state(false);

  async function copy() {
    try {
      await navigator.clipboard.writeText(workflow.mockUrl);
      copied = true;
    } catch {
      /* clipboard blocked */
    }
  }
</script>

{#if isAvailable('mock-url') && workflow.runnability.runnable}
  <section aria-labelledby="wf-glance-title" class="wf-glance">
    <div class="wf-glance-head">
      <h2 id="wf-glance-title">What the workflow renders</h2>
      <span class="wf-glance-lead">One POST of its inputs to the Mock URL plays the {workflow.steps.length} steps on the mocks and answers its outputs.</span>
    </div>
    <div class="wf-glance-url">
      <MethodTag method="POST" />
      <code class="wf-glance-mono" aria-label="Mock URL">{workflow.mockUrl}</code>
      <Button size="sm" aria-label="Copy the Mock URL of {workflow.workflowId}" onclick={copy}>{copied ? 'Copied' : 'Copy'}</Button>
      <Button size="sm" variant="link" onclick={ondetails}>curl and every answer</Button>
    </div>
    <div class="wf-glance-io">
      <div class="wf-mu-box">
        <div class="wf-mu-box-head"><span class="wf-mu-box-title">Request <span class="wf-mu-box-sub">· {preview.requestFrom}</span></span></div>
        <pre class="wf-mu-pre" aria-label="Request body">{JSON.stringify(preview.request, null, 2)}</pre>
      </div>
      <span class="wf-glance-arrow" aria-hidden="true">→</span>
      <div class="wf-mu-box">
        <div class="wf-mu-box-head">
          <span class="wf-mu-box-title">Response <span class="wf-mu-box-sub">· {preview.responseFrom}</span></span>
          <span class="wf-mu-code" data-tone="success">200</span>
        </div>
        <pre class="wf-mu-pre" aria-label="Response body">{JSON.stringify(preview.response, null, 2)}</pre>
      </div>
    </div>
  </section>
{/if}
