import type { SourceDescription } from './types.js';

/*
 * What a source description that is not linked waits for, in words. A source is linked by the title and version of
 * the API it expects (from its readable contract or an ArazzoMetadata), never by a file name.
 */

/** Why a source is not linked and what to do, as the Workflows screen says it. */
export function unlinkedHint(source: Pick<SourceDescription, 'name' | 'url' | 'link'>): string {
  const expected = source.link.status === 'not-linked' ? source.link.expectedApi : undefined;
  if (expected) return `${expected} is not in Microcks yet: import it first, or pick the API to link in the dialog.`;
  return `The contract at ${source.url || source.name} could not be read: link the API in the dialog, or import an ArazzoMetadata naming it.`;
}

/** The same, as the link dialog says it. */
export function linkDialogHint(source: Pick<SourceDescription, 'name' | 'url' | 'link'>): string {
  const expected = source.link.status === 'not-linked' ? source.link.expectedApi : undefined;
  if (expected) return `${source.name} expects ${expected}, which is not in Microcks yet: import it first, or pick the API to link here.`;
  return `The contract at ${source.url || source.name} could not be read: pick the API to link here.`;
}
