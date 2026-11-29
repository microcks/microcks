import assert from 'node:assert/strict';
import { test } from 'node:test';
import { curlSnippet, httpieSnippet } from './snippets.ts';

const spec = (body?: string) => ({
  method: 'POST',
  mockBase: 'http://localhost:8080/rest/OpenAI/1.0',
  pathTemplate: '/v1/chat/completions',
  example: { request: { params: {}, body } },
});

test('the curl body is indented JSON, one field per line', () => {
  const out = curlSnippet(spec('{"model":"gpt","messages":[{"role":"user","content":"hi"}]}') as never);
  assert.equal(
    out,
    `curl -X POST 'http://localhost:8080/rest/OpenAI/1.0/v1/chat/completions' \\
  -H 'Accept: application/json' \\
  -H 'Content-Type: application/json' \\
  -d '{
    "model": "gpt",
    "messages": [
      {
        "role": "user",
        "content": "hi"
      }
    ]
  }'`,
  );
});

test('a quote in the body is escaped for the shell', () => {
  assert.match(curlSnippet(spec('{"content":"it\'s"}') as never), /"it'\\''s"/);
});

test('the HTTPie items go one per line, a nested value as indented JSON', () => {
  const out = httpieSnippet(spec('{"model":"gpt","stream":false,"messages":[{"role":"user","content":"hi"}]}') as never);
  assert.equal(
    out,
    `http POST 'http://localhost:8080/rest/OpenAI/1.0/v1/chat/completions' \\
  Accept:application/json \\
  'model=gpt' \\
  stream:='false' \\
  messages:='[
    {
      "role": "user",
      "content": "hi"
    }
  ]'`,
  );
});

test('an HTTPie body that is not an object is sent raw', () => {
  assert.match(httpieSnippet(spec('[1]') as never), /--raw '\[\n    1\n  \]'$/);
});
