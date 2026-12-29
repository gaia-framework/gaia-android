import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { createBridge, parseConfiguration } from './session-bridge.ts';

const fixture = { endpoint: 'http://127.0.0.1:24562/api/v1', token: 'fixture', sessionId: 'qa-1' };
const session = 'code/sessions/qa-1';
const config = parseConfiguration('\uFEFF' + JSON.stringify(fixture));

test('accepts only a local pilot, disposable session identifier and nonempty credential', () => {
  for (const change of [{ endpoint: 'https://example.org' }, { sessionId: '../other' }, { token: '  ' }]) {
    assert.throws(() => parseConfiguration(JSON.stringify({ ...fixture, ...change })));
  }
});

test('rejects physical serials, unknown flags and extra arguments before starting adb', () => {
  const cli = fileURLToPath(new URL('./device-smoke.ts', import.meta.url));
  const invalid = [
    ['device', 'qa.json'],
    ['emulator-42', 'qa.json', '--other'],
    ['emulator-42', 'qa.json', '--mutate', 'extra'],
  ];
  for (const args of invalid) {
    const result = spawnSync(process.execPath, [cli, ...args], { encoding: 'utf8' });
    assert.equal(result.status, 1);
    assert.match(result.stderr, /Expected emulator serial/);
    assert.equal(result.stdout, '');
  }
});

test('denies unknown callers, other sessions, invalid cursors and writes in read-only mode', async () => {
  let requests = 0;
  const { exchange, nonce } = createBridge(config, false, async () => {
    requests++;
    return Response.json({});
  });

  const denied = [
    { nonce: 'other', path: session },
    { nonce, path: 'code/sessions/other' },
    { nonce, path: 'code/sessions?cursor=x&other=1' },
    { nonce, path: session + '/actions', body: '{"action":"comment"}' },
  ];
  for (const request of denied) await assert.rejects(exchange(request));
  assert.equal(requests, 0);
});

test('filters project and session pages and disables redirects', async () => {
  const { nonce, exchange } = createBridge(config, false, async (url, options) => {
    assert.equal(options?.redirect, 'error');
    assert.equal(options.method, 'GET');
    assert.equal(new Headers(options.headers).get('Authorization'), 'Bearer fixture');
    if (url === fixture.endpoint + '/code/projects') {
      return Response.json({
        version: 5,
        items: [{ sessionId: 'qa-1', projectId: 'one' }, { sessionId: 'other', projectId: 'two' }],
        projects: [{ id: 'one' }, { id: 'two' }],
        linkedChecks: [{ sessionId: 'other', requestId: 'private' }],
        checkBatch: [{ sessionId: 'qa-1' }, { sessionId: 'other' }],
      });
    }
    return Response.json({ sessions: [{ id: 'qa-1' }, { id: 'other' }], next: 'page2', other: 'private' });
  });

  for (const path of ['code/sessions', 'code/sessions?cursor=x%2F2']) {
    assert.equal(await exchange({ nonce, path }), '200\n{"sessions":[{"id":"qa-1"}],"next":"page2"}');
  }
  const projects = await exchange({ nonce, path: 'code/projects' });
  assert.deepEqual(JSON.parse(projects.slice(4)), {
    version: 5,
    items: [{ sessionId: 'qa-1', projectId: 'one' }],
    projects: [{ id: 'one' }],
  });
});

test('permits a single comment and rerun, never publishes or forwards server error bodies', async () => {
  let requests = 0;
  const { nonce, exchange, submittedAll } = createBridge(config, true, async (url, options) => {
    assert.equal(url, fixture.endpoint + '/' + session + '/actions');
    assert.equal(options?.method, 'POST');
    requests++;
    return new Response('private server error', { status: 409 });
  });
  const send = (action: string) => exchange({ nonce, path: session + '/actions', body: JSON.stringify({ action }) });

  await assert.rejects(send('publish'));
  assert.equal(await send('comment'), '409\n{}');
  assert.equal(submittedAll(), false);
  await assert.rejects(send('comment'));
  assert.equal(await send('rerun'), '409\n{}');
  await assert.rejects(send('rerun'));
  assert.equal(submittedAll(), true);
  assert.equal(requests, 2);
});
