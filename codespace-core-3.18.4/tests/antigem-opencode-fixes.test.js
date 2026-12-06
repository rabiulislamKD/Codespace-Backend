'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kt = read('app/src/main/java/com/codespace/android/AndroidAntiGemOpenCodeBridge.kt');
const js = read('codespace-core-3.18.4/src-js/29-antigem-native.js');
const upstream = read('third_party/antigem-opencode/agy_ide_bridge/pkg/opencode/manager.go');
const contract = read('third_party/antigem-opencode/upstream-android-client/opencode/OpenCodeTranscript.kt');
const client = read('third_party/antigem-opencode/upstream-android-client/opencode/OpenCodeBridgeClient.kt');

// ---------------------------------------------------------------- API routing

test('all proxied OpenCode calls use /api/opencode/x/ and management endpoints do not', () => {
  assert.match(kt, /request\(method, "\/api\/opencode\/x" \+ path, body, 75_000\)/);
  assert.match(kt, /request\("GET", "\/api\/health"/);
  assert.match(kt, /request\("GET", "\/api\/opencode\/status"/);
  assert.match(kt, /request\("POST", "\/api\/opencode\/start"/);
  assert.match(kt, /URL\(BASE \+ "\/api\/opencode\/x\/event"\)/);
  assert.doesNotMatch(kt, /request\(method, "\/api\/opencode" \+ path/);
  // only the event stream and call() may address /x/
  assert.equal((kt.match(/\/api\/opencode\/x/g) || []).length, 3); // call(), event stream, path guard
  assert.match(upstream, /path == "\/x" \|\| strings\.HasPrefix\(path, "\/x\/"\)/);
  assert.match(upstream, /pr\.Out\.URL\.Path = "\/api" \+ rest/);
  assert.match(client, /url\("\/x\$path"\)/);
});

test('bridge call rejects paths that could bypass the /x/ proxy prefix', () => {
  assert.match(kt, /path\.startsWith\("\/x\/"\) \|\| path\.startsWith\("\/api\/"\)/);
});

// ---------------------------------------------------------------- HTTP envelopes

test('Kotlin status/ensureOpenCode unwrap the data envelope and check transport + HTTP + body', () => {
  assert.match(kt, /optJSONObject\("data"\)/);
  assert.match(kt, /val reachable = bridgeUp && oc\.optBoolean\("ok"\)/);
  assert.match(kt, /body\(\)\.optBoolean\("running"\)/);
  assert.match(kt, /!started\.optBoolean\("ok"\) \|\| startedBody\.optBoolean\("success"\) == false/);
  // transport failure must never be reported as running
  assert.match(kt, /openCodeRunning", reachable && ocBody\.optBoolean\("running", false\)/);
  assert.match(kt, /put\("ok", code in 200\.\.299\)\.put\("status", code\)\.put\("data", data\)/);
});

test('startup no longer treats an upstream failure as success', () => {
  assert.match(kt, /if \(!reused\.optBoolean\("ok"\)\) return JSONObject\(\)\.put\("ok", false\)/);
  assert.match(kt, /if \(!oc\.optBoolean\("ok"\)\) return JSONObject\(\)\.put\("ok", false\)/);
});

// ---------------------------------------------------------------- SSE fixtures

/** Load the JS module in a fake browser and drive it with realistic upstream events. */
function loadClient(overrides = {}) {
  const calls = [];
  const logs = [];
  const listeners = {};
  const sandbox = {
    window: {
      addEventListener() {}, removeEventListener() {},
      __csAntiGemEvent: null,
      runOpenCodeAntiGemNative: null,
      antigemListOpenCodeSessions: null
    },
    Map, Set, Promise, Date, Math, Number, String, Array, Object, JSON, RegExp, Error,
    setTimeout, clearTimeout,
    ocLocalCall: async (route, body) => {
      calls.push([route, body]);
      if (route === '/opencode/bridge/status') return overrides.status || { running: true, openCodeRunning: true };
      if (route === '/opencode/bridge/start') return { ok: true, workspace: '/workspace' };
      return { ok: true };
    },
    agyCall: async (method, route, body) => {
      calls.push([method, route, body]);
      if (method === 'POST' && route === '/session') return { id: overrides.sid || 'ses_abc' };
      if (method === 'GET' && route.includes('/message?')) return { data: [] };
      return {};
    },
    ocExecLog: (...a) => logs.push(a),
    maFeed: null,
    approve: overrides.approve || (async () => overrides.decision !== undefined ? overrides.decision : true),
    currentOpenCodeModel: () => 'provider/model',
    runOpenCodeAndroidLocal: async () => ({ ok: true, fallback: true }),
    permMeta: () => ({}),
    feedPush: () => 1,
    feedSet: () => {},
    encodeURIComponent
  };
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  // The module assigns to `window.*`; expose the same object as the global `window` alias.
  vm.runInContext('var window = globalThis.window;', sandbox);
  vm.runInContext(js, sandbox);
  return { sandbox: sandbox.window, calls, logs };
}

const ev = (type, properties, extra = {}) => JSON.stringify({ type, properties, ...extra });
const flush = () => new Promise(r => setTimeout(r, 20));
/** agyCall() sends {method,path,body} to /opencode/bridge/call. */
function bridgeCalls(calls) {
  return calls.filter(c => c[0] === '/opencode/bridge/call' && c[1]).map(c => c[1]);
}

test('SSE: text deltas use properties.ordinal and delta, never fabricated text', async () => {
  const { sandbox } = loadClient();
  const run = sandbox.runOpenCodeAntiGemNative('hello', { openCodeSessionId: 'ses_abc' }, null);
  await new Promise(r => setImmediate(r));
  sandbox.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 0, delta: 'Hel' }));
  sandbox.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 0, delta: 'lo' }));
  sandbox.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 0, text: 'Hello' }));
  sandbox.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_abc' }));
  const result = await run;
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.text, 'Hello');
  assert.equal(result.engine, 'antigem-opencode-bridge');
});

test('SSE: reasoning, tool lifecycle and lifecycle events are accepted without entering the answer', async () => {
  const { sandbox } = loadClient();
  const run = sandbox.runOpenCodeAntiGemNative('hi', { openCodeSessionId: 'ses_abc' }, null);
  await new Promise(r => setImmediate(r));
  const p = { sessionID: 'ses_abc', assistantMessageID: 'msg_1' };
  for (const [type, props] of [
    ['session.execution.started', p],
    ['session.reasoning.delta', { ...p, ordinal: 0, delta: 'thinking' }],
    ['session.tool.input.started', { ...p, id: 'call_1', name: 'bash' }],
    ['session.tool.called', { ...p, id: 'call_1', name: 'bash', input: { command: 'ls' } }],
    ['session.tool.progress', { ...p, id: 'call_1', metadata: { output: 'file' } }],
    ['session.tool.success', { ...p, id: 'call_1', content: [{ type: 'text', text: 'done' }] }],
    ['session.tool.failed', { ...p, id: 'call_2', error: { message: 'no' } }],
    ['session.execution.failed', { ...p, error: { message: 'provider 429: free usage limit' } }]
  ]) sandbox.__csAntiGemEvent(ev(type, props));
  const result = await run;
  assert.equal(result.state, 'FAILED');
  assert.match(result.providerError.message, /429/);
  assert.equal(result.text, '');
});

test('SSE: malformed events, heartbeat comments and legacy top-level shapes do not crash', async () => {
  const { sandbox } = loadClient();
  const run = sandbox.runOpenCodeAntiGemNative('hi', { openCodeSessionId: 'ses_abc' }, null);
  await new Promise(r => setImmediate(r));
  sandbox.__csAntiGemEvent('{bad json');
  sandbox.__csAntiGemEvent(null);
  sandbox.__csAntiGemEvent({});
  sandbox.__csAntiGemEvent(': heartbeat');
  sandbox.__csAntiGemEvent(JSON.stringify({ type: 'session.text.delta', sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 1, delta: 'legacy' }));
  sandbox.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 1, text: 'legacy' }));
  sandbox.__csAntiGemEvent(ev('session.idle', { sessionID: 'ses_abc' }));
  const result = await run;
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.text, 'legacy');
});

test('SSE: duplicate and replayed events are ignored', async () => {
  const { sandbox } = loadClient();
  const run = sandbox.runOpenCodeAntiGemNative('hi', { openCodeSessionId: 'ses_abc' }, null);
  await new Promise(r => setImmediate(r));
  const delta = ev('session.text.delta', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 0, delta: 'X' }, { id: 'evt_1' });
  sandbox.__csAntiGemEvent(delta);
  sandbox.__csAntiGemEvent(delta);
  sandbox.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_abc', assistantMessageID: 'msg_1', ordinal: 0, text: 'X' }));
  sandbox.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_abc' }));
  const result = await run;
  assert.equal(result.text, 'X');
});

// ---------------------------------------------------------------- permissions + cancellation

test('permission round trip uses the real reply endpoint and explicit decision', async () => {
  const { sandbox, calls } = loadClient({ decision: false });
  const run = sandbox.runOpenCodeAntiGemNative('hi', { openCodeSessionId: 'ses_abc' }, null);
  await new Promise(r => setImmediate(r));
  sandbox.__csAntiGemEvent(ev('permission.asked', { sessionID: 'ses_abc', id: 'prm_1', action: 'bash', resources: ['rm -rf /tmp'] }));
  await flush();
  const reply = bridgeCalls(calls).find(c => String(c.path).includes('/permission/prm_1/reply'));
  assert.ok(reply, 'permission reply was sent');
  assert.equal(reply.method, 'POST');
  assert.equal(reply.path, '/session/ses_abc/permission/prm_1/reply');
  assert.equal(reply.body.decision, 'reject');
  sandbox.__csAntiGemEvent(ev('session.execution.interrupted', { sessionID: 'ses_abc' }));
  await run;
});

test('Stop aborts only the active session via POST /session/{id}/interrupt', async () => {
  const { sandbox, calls } = loadClient();
  let controller;
  if (typeof AbortController !== 'undefined') controller = new AbortController();
  // signal is supplied explicitly; the module uses signal.addEventListener directly
  const run = sandbox.runOpenCodeAntiGemNative('hi', { openCodeSessionId: 'ses_abc' }, controller ? controller.signal : null);
  await new Promise(r => setImmediate(r));
  if (controller) controller.abort();
  const result = await run;
  assert.equal(result.state, 'INTERRUPTED');
  const interrupt = bridgeCalls(calls).find(c => String(c.path).endsWith('/interrupt'));
  assert.ok(interrupt, 'interrupt request was sent');
  assert.equal(interrupt.path, '/session/ses_abc/interrupt');
});

test('two simultaneous sessions keep their events and permissions isolated', async () => {
  const { sandbox, calls } = loadClient();
  const a = sandbox.runOpenCodeAntiGemNative('A', { openCodeSessionId: 'ses_a' }, null);
  const b = sandbox.runOpenCodeAntiGemNative('B', { openCodeSessionId: 'ses_b' }, null);
  await new Promise(r => setImmediate(r));
  sandbox.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_a', assistantMessageID: 'msg_a', ordinal: 0, delta: 'AAA' }, { id: 'a1' }));
  sandbox.__csAntiGemEvent(ev('session.tool.success', { sessionID: 'ses_a', assistantMessageID: 'msg_a', id: 'tool_a', name: 'bash', content: [{ type: 'text', text: 'tool-a' }] }));
  sandbox.__csAntiGemEvent(ev('permission.asked', { sessionID: 'ses_a', id: 'prm_a', action: 'bash', resources: [] }));
  sandbox.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_b', assistantMessageID: 'msg_b', ordinal: 0, delta: 'BBB' }, { id: 'b1' }));
  sandbox.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_a', assistantMessageID: 'msg_a', ordinal: 0, text: 'AAA' }));
  sandbox.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_b', assistantMessageID: 'msg_b', ordinal: 0, text: 'BBB' }));
  sandbox.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_a' }));
  sandbox.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_b' }));
  await flush();
  const [ra, rb] = await Promise.all([a, b]);
  assert.equal(ra.text, 'AAA');
  assert.equal(rb.text, 'BBB');
  const replies = bridgeCalls(calls).filter(c => String(c.path).includes('/permission/'));
  assert.equal(replies.length, 1);
  assert.match(replies[0].path, /\/session\/ses_a\/permission\/prm_a\/reply/);
  assert.ok(js.includes('runsBySession'));
});

// ---------------------------------------------------------------- Kotlin SSE parsing

test('Kotlin unwraps properties, filters sessions and deduplicates reconnects', () => {
  assert.match(kt, /raw\.optJSONObject\("properties"\) \?: raw\.optJSONObject\("data"\) \?: raw/);
  assert.match(kt, /sid\.isNotBlank\(\) && !eventSessions\.contains\(sid\)\) return false/);
  assert.match(kt, /seenEventIds/);
  assert.match(kt, /line\.startsWith\("data:"\)/);
});

test('upstream contract confirms event names and nested data shape', () => {
  for (const name of [
    'session.text.delta', 'session.reasoning.delta', 'session.tool.called',
    'session.tool.success', 'session.tool.failed', 'session.execution.started',
    'session.execution.succeeded', 'session.execution.interrupted',
    'session.execution.failed', 'permission.asked', 'permission.replied'
  ]) assert.ok(contract.includes('"' + name + '"'), 'upstream event missing: ' + name);
  assert.match(contract, /d\.long\("ordinal"\)/);
  assert.match(contract, /d\.str\("delta"\)/);
  assert.match(client, /OpenCodeJson\.parseToJsonElement/);
});


