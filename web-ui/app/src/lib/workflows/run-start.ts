import type { WorkflowRun } from './types.js';

/** A failed run in which no step was called: Microcks could not start it (for instance the minion did not get it). */
export function didNotStart(run: Pick<WorkflowRun, 'status' | 'steps'> & { origin?: WorkflowRun['origin'] }): boolean {
  return run.origin?.kind !== 'session' && run.status === 'FAILURE' && run.steps.every((s) => s.status === 'not-run');
}

/** A failed verification of a session that received no call of its workflow: the application called nothing. */
export function noCallReceived(run: Pick<WorkflowRun, 'status' | 'steps'> & { origin?: WorkflowRun['origin'] }): boolean {
  return run.origin?.kind === 'session' && run.status === 'FAILURE' && run.steps.every((s) => s.status === 'not-run');
}

/** Why a run that did not start failed, in a sentence: the reason Microcks gave, else that it could not start it. */
export function notStartedExplanation(run: Pick<WorkflowRun, 'message'>): string {
  const reason = run.message?.trim().replace(/\.$/, '') || 'Microcks could not start the run';
  return `${reason}. No step was called.`;
}
