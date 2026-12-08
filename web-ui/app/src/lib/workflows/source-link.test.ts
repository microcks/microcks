import assert from 'node:assert/strict';
import { test } from 'node:test';
import { linkDialogHint, unlinkedHint } from './source-link.ts';

const expecting = { name: 'pastryApi', url: './APIPastry-openapi.yaml', link: { status: 'not-linked' as const, expectedApi: 'API Pastry - 2.0 2.0.0' } };
const unread = { name: 'pastryApi', url: './APIPastry-openapi.yaml', link: { status: 'not-linked' as const } };

test('a source expecting an API names the API to import, never a file', () => {
  assert.equal(unlinkedHint(expecting), 'API Pastry - 2.0 2.0.0 is not in Microcks yet: import it first, or pick the API to link in the dialog.');
  assert.equal(linkDialogHint(expecting), 'pastryApi expects API Pastry - 2.0 2.0.0, which is not in Microcks yet: import it first, or pick the API to link here.');
});

test('a source whose contract could not be read says so and does not promise a link on import', () => {
  assert.equal(unlinkedHint(unread), 'The contract at ./APIPastry-openapi.yaml could not be read: link the API in the dialog, or import an ArazzoMetadata naming it.');
  assert.equal(linkDialogHint(unread), 'The contract at ./APIPastry-openapi.yaml could not be read: pick the API to link here.');
  assert.doesNotMatch(unlinkedHint(unread), /import it first/);
});
