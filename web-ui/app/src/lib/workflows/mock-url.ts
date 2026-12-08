import type { NamedExpression, RunOrigin, WorkflowExample, WorkflowInput, WorkflowRun } from './types.ts';

/** The Mock URL of a workflow (story S27): the title writes its spaces as `+`, like the Mock URLs of APIs. */
export function mockUrlOf(base: string, title: string, version: string, workflowId: string): string {
  return `${base}/workflow/${encodeURIComponent(title).replace(/%20/g, '+')}/${encodeURIComponent(version)}/${encodeURIComponent(workflowId)}`;
}

/**
 * The status the Mock URL answered for a run of it, as Microcks decides it: 200 with the outputs when the run passed,
 * else the error status the mock of the failed step answered, else 502.
 */
export function mockUrlStatus(run: Pick<WorkflowRun, 'status' | 'steps'>): number {
  if (run.status === 'SUCCESS') return 200;
  const failed = run.steps.find((s) => s.status === 'failed');
  const answered = failed?.attempts.at(-1)?.httpStatus;
  return answered !== undefined && answered >= 400 ? answered : 502;
}

/**
 * Where a run came from: Microcks records MOCK_URL for the runs of an application posting to a Mock URL, and SESSION
 * for the verification of a session (Microcks does not know the name of the application that called the mocks).
 */
export function originOf(origin: string | null | undefined, sessionId?: string | null): RunOrigin {
  if (origin === 'SESSION') return { kind: 'session', sessionId: sessionId ?? '', app: 'the application' };
  return origin === 'MOCK_URL' ? { kind: 'mock-url' } : { kind: 'api' };
}

/** A body for the Mock URL curl: the example of each input, else a value of its type. */
export function sampleInputs(inputs: readonly WorkflowInput[]): Record<string, string | number | boolean> {
  return Object.fromEntries(
    inputs.map((i) => {
      const numeric = i.type === 'number' || i.type === 'integer';
      if (i.example !== undefined) return [i.name, numeric ? Number(i.example) : i.type === 'boolean' ? i.example === 'true' : i.example];
      return [i.name, numeric ? 0 : i.type === 'boolean' ? false : ''];
    })
  );
}

/** What a POST to the Mock URL of a workflow sends and gets back, as the first view of the workflow shows it. */
export interface MockUrlPreview {
  request: Record<string, unknown>;
  /** "inputs of the scenario eclair-repriced", "inputs of run #3", "sample inputs" */
  requestFrom: string;
  /** The outputs a passed run answered, else each output with the runtime expression that produces it. */
  response: Record<string, unknown>;
  /** "outputs of run #3", "the outputs of the workflow" */
  responseFrom: string;
}

/**
 * The Mock URL call of a workflow: the inputs of the selected run, else of its first scenario, else a sample; the
 * outputs the run answered when it passed, else the definition of the outputs (what the Mock URL renders).
 */
export function mockUrlPreview(
  workflow: { inputs: readonly WorkflowInput[]; outputs: readonly NamedExpression[] },
  scenarios: readonly Pick<WorkflowExample, 'id' | 'inputs'>[],
  run?: Pick<WorkflowRun, 'number' | 'status' | 'outputs'> & { options: Pick<WorkflowRun['options'], 'inputs'> }
): MockUrlPreview {
  const first = scenarios[0];
  const [request, requestFrom] = run
    ? [run.options.inputs, `inputs of run #${run.number}`]
    : first
      ? [first.inputs, `inputs of the scenario ${first.id}`]
      : [sampleInputs(workflow.inputs), 'sample inputs'];
  const passed = run?.status === 'SUCCESS' && Object.keys(run.outputs).length > 0;
  return passed
    ? { request, requestFrom, response: run.outputs, responseFrom: `outputs of run #${run.number}` }
    : { request, requestFrom, response: Object.fromEntries(workflow.outputs.map((o) => [o.name, o.expression])), responseFrom: 'the outputs of the workflow' };
}
