import type { RunOrigin, WorkflowInput, WorkflowRun } from './types.ts';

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
