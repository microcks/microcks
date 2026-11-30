import type { WorkflowsPayload } from '#lib/workflows/list.js';

/** The workflows Microcks holds; `error` says why they could not be read (Microcks unreachable). */
export const load = async ({ fetch, depends }): Promise<WorkflowsPayload & { error?: string }> => {
  depends('app:workflows');
  const res = await fetch('/api/workflows');
  if (!res.ok) {
    const reason = await res.json().then((b) => (typeof b?.message === 'string' ? b.message : undefined)).catch(() => undefined);
    return { documents: [], workflows: [], runs: [], error: reason ?? `Microcks answered ${res.status}.` };
  }
  return (await res.json()) as WorkflowsPayload;
};
