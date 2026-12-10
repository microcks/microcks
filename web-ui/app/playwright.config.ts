import { defineConfig } from '@playwright/test';

/*
 * End-to-end suite of the workflow screens. It starts its own stack on a brand-new database, filled only through the
 * UI or the public API (scripts/seed-workflows.mjs), as a user would:
 *   - the Microcks app (app/target/quarkus-app) on E2E_MICROCKS_PORT, database e2e-<timestamp>
 *   - the Arazzo minion (minions/workflow/target/quarkus-app) on E2E_MINION_PORT
 *   - the web UI (vite dev) on E2E_UI_PORT
 * Prerequisites: `mvn -Pprod -DskipTests install` at the repository root, and a MongoDB on MONGODB_URL
 * (default mongodb://localhost:27017).
 * Set E2E_CHROMIUM to use an already installed Chromium instead of `npx playwright install chromium`.
 */

const MICROCKS_PORT = Number(process.env.E2E_MICROCKS_PORT ?? 18080);
const MINION_PORT = Number(process.env.E2E_MINION_PORT ?? 18082);
const UI_PORT = Number(process.env.E2E_UI_PORT ?? 15173);
const DATABASE = process.env.E2E_DATABASE ?? `e2e-${Date.now()}`;
export const MICROCKS_URL = `http://localhost:${MICROCKS_PORT}`;
process.env.E2E_MICROCKS_URL = MICROCKS_URL;
process.env.E2E_MINION_PORT = String(MINION_PORT);

export default defineConfig({
  testDir: 'e2e',
  // The scenarios share one Microcks and build on each other, from the empty base onwards.
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: [['list']],
  use: {
    baseURL: `http://127.0.0.1:${UI_PORT}`,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    launchOptions: process.env.E2E_CHROMIUM ? { executablePath: process.env.E2E_CHROMIUM } : {}
  },
  webServer: [
    {
      command: `java -Dquarkus.http.port=${MICROCKS_PORT} -jar ../../app/target/quarkus-app/quarkus-run.jar`,
      url: `${MICROCKS_URL}/api/health`,
      env: {
        KEYCLOAK_ENABLED: 'false',
        MONGODB_DATABASE: DATABASE,
        WORKFLOW_MINION_URL: `http://localhost:${MINION_PORT}`,
        TEST_CALLBACK_URL: MICROCKS_URL
      },
      timeout: 120_000,
      reuseExistingServer: false,
      stdout: 'ignore'
    },
    {
      command: `java -Dquarkus.http.port=${MINION_PORT} -Dmicrocks.url=${MICROCKS_URL} -jar ../../minions/workflow/target/quarkus-app/quarkus-run.jar`,
      url: `http://localhost:${MINION_PORT}/q/health`,
      timeout: 120_000,
      reuseExistingServer: false,
      stdout: 'ignore'
    },
    {
      command: `npx vite dev --host 127.0.0.1 --port ${UI_PORT} --strictPort`,
      url: `http://127.0.0.1:${UI_PORT}/`,
      env: { MICROCKS_API_URL: MICROCKS_URL },
      timeout: 120_000,
      reuseExistingServer: false,
      stdout: 'ignore',
      stderr: 'ignore'
    }
  ]
});
