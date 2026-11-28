/** The URL that launches a run through the API (`POST /api/workflows/documents/{id}/workflows/{wf}/runs`). */
export function runsUrl(host: string, document: { title: string; version: string }, workflowId: string): string {
  // Microcks takes the document by its id or by `<title>:<version>`; the latter is shown, as a script can know it.
  const ref = `${encodeURIComponent(document.title)}:${encodeURIComponent(document.version)}`;
  return `${host}/api/workflows/documents/${ref}/workflows/${encodeURIComponent(workflowId)}/runs`;
}
