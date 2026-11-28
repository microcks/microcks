// Loads the workflow samples of the repository into a Microcks, through its public API only (POST
// /api/artifact/upload), as a user would: the APIs, then the Arazzo documents, then their ArazzoMetadata and
// ArazzoExamples overlays. Nothing is written to the database directly and nothing is invented.
//
// Usage: MICROCKS_URL=http://localhost:8080 node scripts/seed-workflows.mjs [--only apis|arazzo|overlays|all]
//   --only apis      the OpenAPI contracts only
//   --only arazzo    the Arazzo documents only (their sources stay unlinked until the APIs and overlays are loaded)
//   --only overlays  the ArazzoMetadata and ArazzoExamples overlays only
//   --only all       everything, in that order (default)
import { readFile } from 'node:fs/promises';
import { basename, dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const SAMPLES = join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', 'samples');

/** @typedef {'apis' | 'arazzo' | 'overlays'} SeedStep */

/** The samples of each step, as main (true) or secondary (false) artifacts. @type {Record<SeedStep, [string, boolean][]>} */
export const SEED = {
  apis: [
    ['APIPastry-openapi.yaml', true],
    ['OrderStatus-openapi.yaml', true]
  ],
  arazzo: [
    ['APIPastry-scenarios.arazzo.yaml', true],
    ['OrderTracking.arazzo.yaml', true]
  ],
  overlays: [
    ['APIPastry-scenarios.arazzo-metadata.yaml', false],
    ['APIPastry-scenarios.arazzo-examples.yaml', false],
    ['OrderTracking.arazzo-metadata.yaml', false]
  ]
};

/**
 * Uploads one sample; throws with the reason Microcks gives when it refuses it.
 * @param {string} microcksUrl
 * @param {string} file
 * @param {boolean} mainArtifact
 */
export async function upload(microcksUrl, file, mainArtifact) {
  const form = new FormData();
  form.append('file', new Blob([await readFile(join(SAMPLES, file))]), basename(file));
  const res = await fetch(`${microcksUrl}/api/artifact/upload?mainArtifact=${mainArtifact}`, { method: 'POST', body: form });
  const answer = (await res.text()).trim();
  if (!res.ok) throw new Error(`${file} refused (${res.status}): ${answer}`);
  return answer;
}

/**
 * Loads the samples of the given steps, in order.
 * @param {string} microcksUrl
 * @param {SeedStep[]} [steps]
 */
export async function seed(microcksUrl, steps = ['apis', 'arazzo', 'overlays']) {
  const loaded = [];
  for (const step of steps) {
    for (const [file, main] of SEED[step]) loaded.push(`${file} → ${await upload(microcksUrl, file, main)}`);
  }
  return loaded;
}

if (process.argv[1] && fileURLToPath(import.meta.url) === process.argv[1]) {
  const microcksUrl = (process.env.MICROCKS_URL ?? 'http://localhost:8080').replace(/\/$/, '');
  const at = process.argv.indexOf('--only');
  const only = at > 0 ? process.argv[at + 1] : 'all';
  if (!['apis', 'arazzo', 'overlays', 'all'].includes(only)) {
    console.error(`Unknown --only ${only}: use apis, arazzo, overlays or all.`);
    process.exit(2);
  }
  try {
    const steps = only === 'all' ? undefined : [/** @type {SeedStep} */ (only)];
    for (const line of await seed(microcksUrl, steps)) console.log(line);
  } catch (e) {
    console.error(e instanceof Error ? e.message : e);
    process.exit(1);
  }
}
