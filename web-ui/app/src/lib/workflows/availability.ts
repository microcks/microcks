/*
 * Which Arazzo features work on the documents Microcks holds. The screens come from the Deep Ink mockup and show every
 * feature of the story map; the ones whose story is not ported yet are still drawn but disabled (never hidden).
 *
 * To switch a feature on once its story is ported, flip its entry in `PORTED` to `true`: nothing else changes.
 */

export type WorkflowFeature =
  /** Generating a missing mock example with the AI Copilot. */
  | 'ai-copilot'
  /** Editing the document or the workflow (the Loom edit): Microcks keeps documents as imported (PUT refused). */
  | 'document-edit'
  /** Calling a workflow through its Mock URL (story S27). */
  | 'mock-url'
  /** Verification sessions (stories S15, S16, S17). */
  | 'sessions';

/** Whether the backend serves the feature. */
export const PORTED: Readonly<Record<WorkflowFeature, boolean>> = {
  'ai-copilot': false,
  'document-edit': false,
  'mock-url': true,
  sessions: true
};

/** Why a feature is disabled; only the features not ported yet have a reason. */
const REASON: Readonly<Partial<Record<WorkflowFeature, string>>> = {
  'ai-copilot': 'Not available yet: AI generation is not connected to imported documents',
  'document-edit': 'Not available yet: Microcks keeps the document as imported, edit the file and import it again'
};

/** Whether `feature` can be used: once its story is ported. */
export function isAvailable(feature: WorkflowFeature): boolean {
  return PORTED[feature];
}

/** The `title` of a disabled control; undefined while the feature is available. */
export function unavailableReason(feature: WorkflowFeature): string | undefined {
  return isAvailable(feature) ? undefined : REASON[feature];
}

/** The feature behind a run origin or run-target filter (Mock URL, Session); the other filters need none. */
export function filterFeature(filter: string): WorkflowFeature | undefined {
  return filter === 'mock-url' ? 'mock-url' : filter === 'session' ? 'sessions' : undefined;
}

/** Whether a run origin filter has runs to show: Mock URL and Session runs only exist where their feature does. */
export function isFilterAvailable(filter: string): boolean {
  const feature = filterFeature(filter);
  return feature === undefined || isAvailable(feature);
}
