import type { WorkflowDocument, Session, SourceProtocol, Workflow, WorkflowExample, WorkflowRun } from '#lib/workflows/types.js';
import type { WorkflowsPayload } from '#lib/workflows/list.js';
import { mockUrlOf } from '#lib/workflows/mock-url.js';
import { dependsOnOf, messagingOf, runnabilityOf } from '#lib/workflows/step-mapping.js';
import { toActions } from '#lib/workflows/attempts.js';
import { toWorkflowExample, type BackendExample } from '#lib/workflows/examples.js';
import { documentOrigin, jobOfDocument } from '#lib/workflows/source-job.js';
import type { ImportAnalysis } from '#lib/workflows/import-analysis.js';
import { parse as parseYaml, stringify as stringifyYaml } from 'yaml';
import { formatRelative } from '#lib/format.js';
import { MICROCKS_API_URL } from './auth.js';
import {
  BackendError,
  fetchWorkflowDocuments,
  fetchBackendJobs,
  type BackendJob,
  fetchWorkflowSource,
  fetchWorkflowDetail,
  fetchWorkflowRunCount,
  analyseImportedArazzoDocument,
  protocolOf,
  relinkWorkflowDocumentSources,
  type BackendLinks,
  type BackendWorkflowDocumentSummary,
  type BackendWorkflowStep,
  type BackendWorkflowDetail
} from './backend';
import type { Criterion, StepParameter, WorkflowInput } from '#lib/workflows/types.js';
import { realRunsOf } from './workflow-runs';
import { withSessionLabels } from '#lib/workflows/sessions.js';
import { sessionsOf } from './workflow-sessions';
import { getService, refreshServices } from './store';

/*
 * Arazzo documents, workflows, runs, sessions and examples come from the Microcks backend (`/api/workflows`), mapped to
 * the UI types of the Deep Ink mockup. Nothing is simulated: an empty Microcks shows empty screens, and an unreachable
 * one makes these functions throw a BackendError (503) that the routes return as is.
 */

export interface WorkflowDetailPayload {
  document: WorkflowDocument;
  workflow: Workflow;
  runs: WorkflowRun[];
  sessions: Session[];
  examples: WorkflowExample[];
  /** How many runs the workflow has in Microcks (the runs above are the latest ones only). */
  runCount: number;
  /** The workflows of the same document, this one included. */
  siblings: Workflow[];
}

const key = (docId: string, workflowId: string) => `${docId}/${workflowId}`;

type Obj = Record<string, any>;

/** The source descriptions as written in the document: type and URL are not in the backend summary. */
function sourceDescriptionsOf(content: string | undefined): Map<string, { type: 'openapi' | 'asyncapi'; url: string }> {
  const out = new Map<string, { type: 'openapi' | 'asyncapi'; url: string }>();
  let doc: Obj | undefined;
  try {
    doc = content ? (parseYaml(content) as Obj) : undefined;
  } catch {
    doc = undefined;
  }
  for (const sd of Array.isArray(doc?.sourceDescriptions) ? (doc!.sourceDescriptions as Obj[]) : []) {
    out.set(String(sd.name), { type: sd.type === 'asyncapi' ? 'asyncapi' : 'openapi', url: String(sd.url ?? '') });
  }
  return out;
}


/** Microcks keeps the links of an ArazzoMetadata, not its file: the file is named after the document it applies to. */
const metadataFileOf = (summary: BackendWorkflowDocumentSummary) =>
  `${summary.title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')}.arazzo-metadata.yaml`;

/** The ArazzoMetadata giving these links, as Microcks imports it. */
function metadataYaml(title: string, version: string, links: Map<string, readonly [string, string]>): string {
  const q = (v: string) => JSON.stringify(v);
  return [
    'apiVersion: mocks.microcks.io/v1alpha1',
    'kind: ArazzoMetadata',
    'metadata:',
    `  name: ${q(title)}`,
    `  version: ${q(version)}`,
    'sources:',
    ...[...links].flatMap(([source, [api, v]]) => [`  ${q(source)}:`, `    name: ${q(api)}`, `    version: ${q(v)}`])
  ].join('\n') + '\n';
}

const linksOf = (summary: BackendWorkflowDocumentSummary) =>
  new Map(
    summary.sources.filter((s) => s.link.apiName).map((s) => [s.link.sourceName, [s.link.apiName!, s.link.apiVersion ?? ''] as const])
  );

/** ArazzoMetadata of a real document, rebuilt from the links Microcks holds; null when it has none. */
export async function getDocumentMetadata(docId: string, token?: string): Promise<string | null | undefined> {
  const summary = (await fetchWorkflowDocuments(token)).find((d) => d.id === docId);
  if (!summary) return undefined;
  const links = linksOf(summary);
  return links.size ? metadataYaml(summary.title, summary.version, links) : null;
}

/** The ArazzoExamples giving these examples, as Microcks imports it. */
function examplesYaml(title: string, version: string, examples: BackendExample[]): string {
  const workflows: Record<string, Record<string, unknown>> = {};
  for (const e of examples) {
    (workflows[e.workflowId] ??= {})[e.name] = {
      ...(e.inputs && Object.keys(e.inputs).length ? { inputs: e.inputs } : {}),
      ...(e.steps?.length
        ? { steps: Object.fromEntries(e.steps.map((s) => [s.stepId, { status: s.status, ...(s.outputs && Object.keys(s.outputs).length ? { outputs: s.outputs } : {}) }])) }
        : {}),
      ...(e.stopsAt ? { stopsAt: e.stopsAt } : {}),
      ...(e.outputs && Object.keys(e.outputs).length ? { outputs: e.outputs } : {})
    };
  }
  return stringifyYaml({ apiVersion: 'mocks.microcks.io/v1alpha1', kind: 'ArazzoExamples', metadata: { name: title, version }, workflows });
}

/** ArazzoExamples of a real document, rebuilt from the examples Microcks holds; null when it has none. */
export async function getDocumentExamples(docId: string, token?: string): Promise<string | null | undefined> {
  const summary = (await fetchWorkflowDocuments(token)).find((d) => d.id === docId);
  if (!summary) return undefined;
  const details = await Promise.all(summary.workflows.map((w) => fetchWorkflowDetail(docId, w.status.workflowId, token)));
  const examples = details.flatMap((d) => d?.examples ?? []);
  return examples.length ? examplesYaml(summary.title, summary.version, examples) : null;
}

function toDocument(
  summary: BackendWorkflowDocumentSummary,
  details: BackendWorkflowDetail[],
  content: string | undefined,
  job: BackendJob | undefined
): WorkflowDocument {
  const described = sourceDescriptionsOf(content);
  const counts = new Map(details[0]?.sources.map((s) => [s.link.sourceName, s]) ?? []);
  const ago = (ms: number) => formatRelative(new Date(ms).toISOString());
  return {
    id: summary.id,
    apiId: summary.id,
    file: summary.fileName ?? `${summary.title}.arazzo.yaml`,
    title: summary.title,
    format: summary.format,
    formatVersion: summary.formatVersion,
    version: summary.version,
    origin: documentOrigin(job, summary.importDate === undefined ? undefined : Number(new Date(summary.importDate)), ago),
    ...(job ? { job: { id: job.id, name: job.name } } : {}),
    sources: summary.sources.map((s) => {
      const sd = described.get(s.link.sourceName);
      const type = sd?.type ?? (s.apiType === 'EVENT' ? 'asyncapi' : 'openapi');
      const used = counts.get(s.link.sourceName);
      return {
        name: s.link.sourceName,
        type,
        url: sd?.url ?? '',
        link: s.link.linked && s.apiId
          ? {
              status: 'linked' as const,
              serviceId: s.apiId,
              protocol: protocolOf(s.apiType ?? 'REST') as SourceProtocol,
              operationsFound: used ? `${used.usedOperations} of ${used.operations} found` : 'linked'
            }
          : {
              status: 'not-linked' as const,
              ...(s.link.apiName ? { expectedApi: `${s.link.apiName} ${s.link.apiVersion ?? ''}`.trim() } : {})
            }
      };
    }),
    metadata: summary.sources.some((s) => s.link.apiName) ? metadataFileOf(summary) : undefined,
    workflowIds: summary.workflows.map((w) => w.status.workflowId),
    importIssues: []
  };
}

const INPUT_TYPES: WorkflowInput['type'][] = ['string', 'number', 'integer', 'boolean'];

const IN: Record<string, StepParameter['in']> = { path: 'path', query: 'query', header: 'header' };

function toCriterion(c: BackendWorkflowStep['successCriteria'][number]): Criterion {
  return c.type === 'regex' && c.context
    ? { type: 'regex', context: c.context, condition: c.condition }
    : { type: 'simple', condition: c.condition };
}

const named = (m: Record<string, string> | undefined) => Object.entries(m ?? {}).map(([name, expression]) => ({ name, expression }));

function toWorkflow(d: BackendWorkflowDetail, status: BackendWorkflowDocumentSummary['workflows'][number] | undefined): Workflow {
  const dependsOn = dependsOnOf(d.steps.map((st) => ({ stepId: st.stepId, dependsOn: st.dependsOn ?? [], prerequisites: st.prerequisites ?? [] })));
  return {
    workflowId: d.workflowId,
    documentId: d.documentId,
    summary: d.summary || status?.description || d.workflowId,
    description: d.description ?? undefined,
    inputs: d.inputs.map((i) => ({ name: i.name, type: INPUT_TYPES.includes(i.type as never) ? (i.type as WorkflowInput['type']) : 'string' })),
    steps: d.steps.map((st, i) => {
      const messaging = messagingOf(st.messaging, st.operation.channel);
      return {
        stepId: st.stepId,
        sourceName: st.operation.sourceName,
        operationId: st.operation.operationId,
        method: st.operation.method ?? '',
        // As in the mockup, an AsyncAPI step shows its channel where an HTTP step shows its path.
        path: (messaging && st.operation.channel) || st.operation.path || '',
        description: st.description ?? '',
        parameters: st.parameters.map((p) => ({ name: p.name, in: IN[p.in] ?? 'query', value: p.value })),
        requestBody: st.requestBody?.payload ?? undefined,
        successCriteria: st.successCriteria.map(toCriterion),
        onSuccess: toActions(st.onSuccess),
        onFailure: toActions(st.onFailure),
        outputs: named(st.outputs),
        ...(dependsOn[i] ? { dependsOn: dependsOn[i] } : {}),
        ...(st.prerequisites?.length ? { prerequisites: st.prerequisites } : {}),
        ...(messaging ? { messaging } : {})
      };
    }),
    outputs: named(d.outputs),
    mockUrl: mockUrlOf(MICROCKS_API_URL, d.title, d.version, d.workflowId),
    runnability: runnabilityOf(status?.status)
  };
}

/** What one read of the backend gives: its own result, never shared between requests. */
interface Read {
  documents: WorkflowDocument[];
  workflows: Workflow[];
  examples: Map<string, WorkflowExample[]>;
}

/**
 * Reads the documents with their workflows from the backend: every document, or only `onlyDocId` (the summaries list
 * is read either way, the sources and workflow details of that document only). Throws a BackendError (503) when the
 * backend is unreachable.
 */
async function fetchReal(token?: string, onlyDocId?: string): Promise<Read> {
  let summaries: BackendWorkflowDocumentSummary[];
  try {
    summaries = await fetchWorkflowDocuments(token);
  } catch (e) {
    if (e instanceof BackendError && e.status === 404) {
      throw new BackendError(`The Microcks backend at ${MICROCKS_API_URL} does not serve workflows (/api/workflows).`, 503);
    }
    throw e;
  }
  if (onlyDocId !== undefined) summaries = summaries.filter((s) => s.id === onlyDocId);
  const documents: WorkflowDocument[] = [];
  const workflows: Workflow[] = [];
  const examplesByWorkflow: [string, WorkflowExample[]][] = [];
  const jobs = summaries.length ? await fetchBackendJobs(token).catch(() => [] as BackendJob[]) : [];
  await Promise.all(
    summaries.map(async (summary) => {
      const [content, ...details] = await Promise.all([
        fetchWorkflowSource(summary.id, token),
        ...summary.workflows.map((w) => fetchWorkflowDetail(summary.id, w.status.workflowId, token))
      ]);
      const found = details.filter((d): d is BackendWorkflowDetail => d !== undefined);
      documents.push(toDocument(summary, found, content as string | undefined, jobOfDocument(jobs, summary.id)));
      for (const d of found) examplesByWorkflow.push([key(summary.id, d.workflowId), (d.examples ?? []).map(toWorkflowExample)]);
      for (const d of found) workflows.push(toWorkflow(d, summary.workflows.find((w) => w.status.workflowId === d.workflowId)));
    })
  );
  const order = new Map(summaries.map((s, i) => [s.id, i]));
  documents.sort((a, b) => order.get(a.id)! - order.get(b.id)!);
  workflows.sort((a, b) => order.get(a.documentId)! - order.get(b.documentId)!);
  return { documents, workflows, examples: new Map(examplesByWorkflow) };
}

/** Workflows screen: the documents and workflows Microcks holds, with their recent runs. */
export async function listWorkflowsPayload(token?: string): Promise<WorkflowsPayload> {
  await refreshServices(token);
  const { documents, workflows } = await fetchReal(token);
  // The list shows the last run of each workflow: only that one is read in full.
  const runs = await realRunsOf(documents.map((d) => d.id), workflows, token, 'latest');
  return { documents, workflows, runs };
}

/** Workflow page; undefined when Microcks knows neither the document nor the workflow. */
export async function getWorkflowDetail(docId: string, workflowId: string, token?: string): Promise<WorkflowDetailPayload | undefined> {
  const read = await fetchReal(token, docId);
  const document = read.documents[0];
  const workflow = read.workflows.find((w) => w.workflowId === workflowId);
  if (!document || !workflow) return undefined;
  const [listed, sessions, runCount] = await Promise.all([
    realRunsOf([docId], [workflow], token),
    sessionsOf(docId, workflowId, token),
    fetchWorkflowRunCount(docId, workflowId, token)
  ]);
  const runs = withSessionLabels(listed.filter((r) => r.workflowId === workflowId), sessions);
  return { document, workflow, siblings: read.workflows, runs, sessions, examples: read.examples.get(key(docId, workflowId)) ?? [], runCount };
}

/** Source tab: the document as uploaded. */
export async function getDocumentSource(docId: string, token?: string): Promise<string | undefined> {
  return fetchWorkflowSource(docId, token);
}

/**
 * The links of a real document with one source description linked (or linked again) to an API of Microcks, as
 * Microcks takes them (story S19), after the same checks as the dialog.
 */
async function linksWith(
  docId: string,
  name: string,
  serviceId: string,
  token?: string
): Promise<{ links: BackendLinks } | { error: string; status: number }> {
  const summaries = await fetchWorkflowDocuments(token);
  const summary = summaries.find((d) => d.id === docId);
  if (!summary) return { error: `Document "${docId}" does not exist.`, status: 404 };
  if (!summary.sources.some((s) => s.link.sourceName === name)) {
    return { error: `Source "${name}" does not exist in ${summary.fileName ?? summary.title}.`, status: 404 };
  }
  await refreshServices(token);
  const service = getService(serviceId);
  if (!service) return { error: `Service "${serviceId}" does not exist.`, status: 422 };
  const content = await fetchWorkflowSource(docId, token);
  const type = sourceDescriptionsOf(content).get(name)?.type ?? 'openapi';
  if ((type === 'asyncapi') !== (service.protocol === 'EVENT')) {
    return { error: `${name} is ${type === 'asyncapi' ? 'an AsyncAPI' : 'an OpenAPI'} source: pick a matching API.`, status: 422 };
  }
  const links: BackendLinks = Object.fromEntries([...linksOf(summary)].map(([source, [apiName, apiVersion]]) => [source, { name: apiName, version: apiVersion }]));
  links[name] = { serviceId: service.id, name: service.name, version: service.version };
  return { links };
}

/** What Microcks makes of a document if this source were linked to this API; nothing is stored. */
export async function analyseLink(docId: string, name: string, serviceId: string, token?: string): Promise<ImportAnalysis | { error: string; status: number }> {
  const out = await linksWith(docId, name, serviceId, token);
  if ('error' in out) return out;
  return (await analyseImportedArazzoDocument(docId, out.links, token)) ?? { error: `Document "${docId}" does not exist.`, status: 404 };
}

/** Links a source description of a real document to a Microcks API: the links replace those of its ArazzoMetadata. */
export async function linkRealSource(
  docId: string,
  name: string,
  serviceId: string,
  token?: string
): Promise<WorkflowDocument | { error: string; status: number }> {
  const out = await linksWith(docId, name, serviceId, token);
  if ('error' in out) return out;
  if (!(await relinkWorkflowDocumentSources(docId, out.links, token))) return { error: `Document "${docId}" does not exist.`, status: 404 };
  return (await fetchReal(token, docId)).documents[0] ?? { error: `Document "${docId}" does not exist.`, status: 404 };
}

/** A real document as the screens show it, read again from the backend (e.g. right after an import). */
export async function workflowDocumentOf(docId: string, token?: string): Promise<WorkflowDocument | undefined> {
  return (await fetchReal(token, docId)).documents[0];
}
