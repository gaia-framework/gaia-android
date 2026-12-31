import { randomUUID } from 'node:crypto';

const endpoint = 'http://127.0.0.1:24562/api/v1';
const sessionPage = /^code\/sessions\?cursor=(?:[A-Za-z0-9_.*-]|%[A-Fa-f0-9]{2})+$/;

type JsonObject = Record<string, unknown>;
type Action = 'comment' | 'rerun';

function isObject(value: unknown): value is JsonObject {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function parseConfiguration(source: string): { token: string; sessionId: string } {
  const config: unknown = JSON.parse(source.replace(/^\uFEFF/, ''));
  if (!isObject(config) || config.endpoint !== endpoint ||
      typeof config.sessionId !== 'string' || !/^[a-zA-Z0-9_-]+$/.test(config.sessionId) ||
      typeof config.token !== 'string' || !config.token.trim()) {
    throw new Error('Invalid local Code QA configuration');
  }

  return { token: config.token, sessionId: config.sessionId };
}

function rows(value: unknown): JsonObject[] {
  if (!Array.isArray(value) || !value.every(isObject)) throw new Error('Invalid list response');
  return value;
}

function scopedList(path: string, result: unknown, sessionId: string): unknown {
  if (path === 'code/projects') {
    if (!isObject(result)) throw new Error('Invalid project list');
    const items = rows(result.items).filter(item => item.sessionId === sessionId);
    const projects = rows(result.projects).filter(project =>
      typeof project.id === 'string' && items.some(item => item.projectId === project.id),
    );
    // Linked checks and check batches contain request IDs and revisions for other sessions.
    return { version: result.version, items, projects };
  }

  if (path === 'code/sessions' || sessionPage.test(path)) {
    if (!isObject(result)) throw new Error('Invalid session list');
    return { sessions: rows(result.sessions).filter(item => item.id === sessionId), next: result.next };
  }

  return result;
}

function allowedAction(body: string): Action {
  const request: unknown = JSON.parse(body);
  if (!isObject(request) || (request.action !== 'rerun' && request.action !== 'comment')) {
    throw new Error('Unsupported QA action');
  }

  return request.action;
}

// A new nonce and mutation budget belong to each instrumentation run.
export function createBridge(
  config: ReturnType<typeof parseConfiguration>,
  mutate: boolean,
  send: typeof fetch = fetch,
) {
  const nonce = 'gaia-code-qa-' + randomUUID();
  const session = 'code/sessions/' + config.sessionId;
  const reads = new Set(['code/capabilities', 'code/sessions', 'code/projects', session, session + '/freshness']);
  const submitted = new Set<Action>();

  async function exchange(message: unknown): Promise<string> {
    if (!isObject(message) || message.nonce !== nonce || typeof message.path !== 'string') {
      throw new Error('Invalid QA request');
    }

    const { path, body } = message;
    let action: Action | undefined;
    if (body !== undefined) {
      if (!mutate || path !== session + '/actions' || typeof body !== 'string') {
        throw new Error('Write denied');
      }
      action = allowedAction(body);
      if (submitted.has(action)) throw new Error('Duplicate QA action');
      submitted.add(action);
    } else if (!reads.has(path) && !sessionPage.test(path)) {
      throw new Error('Read denied');
    }

    const response = await send(endpoint + '/' + path, {
      method: action ? 'POST' : 'GET',
      headers: { Authorization: 'Bearer ' + config.token, 'Content-Type': 'application/json' },
      redirect: 'error',
      signal: AbortSignal.timeout(55_000),
      ...(body === undefined ? {} : { body }),
    });
    if (action) console.log(action, response.status);
    if (!response.ok) return response.status + '\n{}';

    const result: unknown = await response.json();
    return response.status + '\n' + JSON.stringify(scopedList(path, result, config.sessionId));
  }

  return { nonce, exchange, submittedAll: () => !mutate || submitted.size === 2 };
}
