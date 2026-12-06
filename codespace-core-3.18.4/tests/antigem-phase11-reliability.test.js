'use strict';
/* Phase 11 regression tests: real bridge client driven in a VM + static Android supervisor audit.
   No mocked successes: the client is executed against controlled local-API responses and every
   claimed result is checked against the events/persisted messages it actually received. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const js = read('codespace-core-3.18.4/src-js/29-antigem-native.js');
const kt = read('app/src/main/java/com/codespace/android/AndroidAntiGemOpenCodeBridge.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const gradle = read('app/build.gradle');
const flush = ms => new Promise(r => setTimeout(r, ms || 20));

function loadClient(overrides = {}) {
  const calls = [];
  const logs = [];
  const sandbox = {
    window: { __csAntiGemEvent: null, runOpenCodeAntiGemNative: null, antigemListOpenCodeSessions: null },
    Map, Set, Promise, Date, Math, Number, String, Array, Object, JSON, RegExp, Error,
    setTimeout, clearTimeout, encodeURIComponent,
    ocLocalCall: async (route, body) => {
      calls.push([route, body]);
      if (route === '/opencode/bridge/status') return overrides.status || { running: true, openCodeRunning: true };
      if (route === '/opencode/bridge/start') {
        if (overrides.startThrows) throw new Error('native start failed');
        return overrides.start || { ok: true, workspace: '/workspace' };
      }
      if (route === '/opencode/bridge/events/start') return overrides.eventsStart || { ok: true };
      if (route === '/git/status') return { ok: true, files: ['a.txt'] };
      if (route === '/opencode/bridge/call') {
        const custom = overrides.bridgeCall
          ? overrides.bridgeCall(body, calls)
          : (String(body.path).includes('/message?')
              ? { data: { data: overrides.messages || (overrides.finalText
                  ? [{ role: 'assistant', parts: [{ type: 'text', text: overrides.finalText }] }] : []) } }
              : {});
        return Promise.resolve(custom).then(r => (r && typeof r === 'object' && !('ok' in r)) ? Object.assign({ ok: true }, r) : r);
      }
      return { ok: true };
    },
    ocExecLog: (...a) => logs.push(a),
    maFeed: null,
    approve: async () => true,
    currentOpenCodeModel: () => 'provider/model',
    runOpenCodeAndroidLocal: async () => ({ ok: true, fallback: true }),
    permMeta: () => ({}),
    feedPush: () => 1,
    feedSet: () => {}
  };
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  vm.runInContext('var window = globalThis.window;', sandbox);
  vm.runInContext(js, sandbox);
  return { window: sandbox.window, calls, logs };
}

const ev = (type, properties, extra = {}) => JSON.stringify({ type, properties, ...extra });
const bridgeCalls = calls => calls.filter(c => c[0] === '/opencode/bridge/call' && c[1]).map(c => c[1]);

// ------------------------------------------------------------ lifecycle / reliability

test('a thrown native bridge start reaches the unchanged CLI fallback', async () => {
  const { window, logs } = loadClient({ startThrows: true });
  const result = await window.runOpenCodeAntiGemNative('task', {}, null);
  assert.deepEqual(result, { ok: true, fallback: true });
  assert.ok(logs.some(l => l[1] && l[1].route === 'fallback-cli'));
});

test('a rejected event subscription never sends the prompt and falls back', async () => {
  const { window, calls, logs } = loadClient({ eventsStart: { ok: false, error: 'no stream' } });
  const sess = {};
  const result = await window.runOpenCodeAntiGemNative('task', sess, null);
  assert.deepEqual(result, { ok: true, fallback: true });
  assert.equal(bridgeCalls(calls).filter(c => c.path.endsWith('/prompt')).length, 0);
  assert.ok(logs.some(l => l[1] && /fallback-cli/.test(l[1].route || '')));
});

test('event stream close resubscribes for the live session and reconnect count is reported', async () => {
  const { window, calls } = loadClient({ finalText: 'verified output' });
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_s' }, null);
  await flush();
  window.__csAntiGemEvent(ev('bridge.event-stream.reconnecting', { attempt: 3 }));
  window.__csAntiGemEvent(ev('bridge.event-stream.closed', {}));
  await flush();
  const subs = calls.filter(c => c[0] === '/opencode/bridge/events/start');
  assert.equal(subs.length, 2);
  assert.equal(subs[1][1].sessionId, 'ses_s');
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_s' }));
  const result = await run;
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.verification.streamReconnects, 3);
});

test('unsubscription is scoped to the finishing session, never to other runs', async () => {
  const { window, calls } = loadClient({ finalText: 'verified output' });
  const a = window.runOpenCodeAntiGemNative('A', { openCodeSessionId: 'ses_a' }, null);
  const b = window.runOpenCodeAntiGemNative('B', { openCodeSessionId: 'ses_b' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_a' }));
  assert.equal((await a).state, 'COMPLETED');
  const stops = calls.filter(c => c[0] === '/opencode/bridge/events/stop');
  assert.equal(stops[stops.length - 1][1].sessionId, 'ses_a');
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_b' }));
  assert.equal((await b).state, 'COMPLETED');
});

test('duplicate prompts in the same session are suppressed without a fallback run', async () => {
  const { window, calls } = loadClient({ finalText: 'verified output' });
  const sess = { openCodeSessionId: 'ses_dup' };
  const first = window.runOpenCodeAntiGemNative('A', sess, null);
  await flush();
  const duplicate = await window.runOpenCodeAntiGemNative('B', sess, null);
  assert.equal(duplicate.state, 'DUPLICATE_SUPPRESSED');
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_dup' }));
  assert.equal((await first).state, 'COMPLETED');
  const prompts = bridgeCalls(calls).filter(c => c.path.endsWith('/prompt'));
  assert.equal(prompts.length, 1, 'only one real prompt was sent');
});

// ------------------------------------------------------------ text / tools / verification

test('text parts from different assistant messages are never overwritten', async () => {
  const { window } = loadClient();
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_m' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_m', assistantMessageID: 'm1', ordinal: 0, delta: 'A' }));
  window.__csAntiGemEvent(ev('session.text.delta', { sessionID: 'ses_m', assistantMessageID: 'm2', ordinal: 0, delta: 'B' }));
  window.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_m', assistantMessageID: 'm1', ordinal: 0, text: 'A' }));
  window.__csAntiGemEvent(ev('session.text.ended', { sessionID: 'ses_m', assistantMessageID: 'm2', ordinal: 0, text: 'B' }));
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_m' }));
  const result = await run;
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.text, 'A\nB');
  assert.equal(result.verification.changes.files, 1);
});

test('a persisted tool error blocks the success report', async () => {
  const messages = [{ role: 'assistant', parts: [
    { type: 'tool', tool: 'edit', state: { status: 'error', error: { message: 'patch rejected' } } },
    { type: 'text', text: 'claimed done' }
  ] }];
  const { window } = loadClient({ bridgeCall: req => req.path.includes('/message?') ? { data: { data: messages } } : {} });
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_e' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_e' }));
  const result = await run;
  assert.equal(result.ok, false);
  assert.equal(result.state, 'FAILED');
  assert.equal(result.providerError.type, 'bridge-verification');
  assert.equal(result.verification.errors[0].name, 'edit');
  assert.match(result.verification.errors[0].error, /patch rejected/);
});

test('success with no persisted answer is never reported as completed', async () => {
  const { window } = loadClient();
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_empty' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_empty' }));
  const result = await run;
  assert.equal(result.ok, false);
  assert.equal(result.state, 'FAILED');
  assert.match(result.providerError.message, /no assistant text/);
});

test('a verification transport error after prompting is never resent on the CLI', async () => {
  const { window, calls, logs } = loadClient({ bridgeCall: req => {
    if (String(req.path).includes('/message?')) throw new Error('message read failed');
    return {};
  } });
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_v' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_v' }));
  const result = await run;
  assert.equal(result.state, 'FAILED');
  assert.equal(result.providerError.type, 'bridge-verification');
  assert.equal(bridgeCalls(calls).filter(c => c.path.endsWith('/prompt')).length, 1);
  assert.ok(!logs.some(l => l[1] && l[1].route === 'fallback-cli'), 'no duplicate CLI task');
});

test('live tool events are recorded per call and persisted states are checked separately', async () => {
  const { window } = loadClient({ bridgeCall: req => req.path.includes('/message?') ? { data: { data: [
    { role: 'assistant', parts: [
      { type: 'tool', tool: 'bash', state: { status: 'completed' } },
      { type: 'text', text: 'real output' }
    ] } ] } } : {} });
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_t' }, null);
  await flush();
  window.__csAntiGemEvent(ev('session.tool.input.started', { sessionID: 'ses_t', callID: 'c1', name: 'bash' }));
  window.__csAntiGemEvent(ev('session.tool.success', { sessionID: 'ses_t', callID: 'c1', name: 'bash' }));
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_t' }));
  const result = await run;
  assert.equal(result.state, 'COMPLETED');
  assert.equal(result.verification.tools[0].status, 'completed');
  assert.equal(result.verification.text, 'real output');
});

// ------------------------------------------------------------ session persistence / cancellation

test('an explicitly stale persisted session id is replaced by a newly created real session', async () => {
  const { window, calls } = loadClient({
    status: { running: true, openCodeRunning: true, workspace: '/workspace' },
    finalText: 'verified output',
    bridgeCall: req => {
    if (req.path === '/session/ses_old') return { data: { data: { id: 'ses_other' } } };
    if (req.path === '/session/ses_new') return { data: { data: { id: 'ses_new' } } };
    if (req.path === '/session' && req.method === 'POST') return { data: { id: 'ses_new' } };
    if (req.path.includes('/message?')) return { data: { data: [{ role: 'assistant', parts: [{ type: 'text', text: 'verified output' }] }] } };
    return {};
  } });
  const sess = { openCodeSessionId: 'ses_old' };
  const run = window.runOpenCodeAntiGemNative('task', sess, null);
  await flush();
  const created = bridgeCalls(calls).find(c => c.path === '/session' && c.method === 'POST');
  assert.ok(created, 'a real session was created after the stale id was detected');
  assert.equal(created.body.location.directory, '/workspace');
  window.__csAntiGemEvent(ev('session.execution.succeeded', { sessionID: 'ses_new' }));
  const result = await run;
  assert.equal(result.sessionId, 'ses_new');
  assert.equal(sess.openCodeSessionId, 'ses_new');
});

test('interruption confirmation is bounded when the interrupt request never returns', async () => {
  const { window, calls } = loadClient({ bridgeCall: req => req.path.endsWith('/interrupt') ? new Promise(() => {}) : {} });
  const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
  const start = Date.now();
  const run = window.runOpenCodeAntiGemNative('task', { openCodeSessionId: 'ses_i' }, controller ? controller.signal : null);
  await flush();
  if (controller) controller.abort();
  const result = await run;
  assert.equal(result.state, 'INTERRUPTED');
  assert.equal(result.interruptConfirmed, false);
  assert.ok(Date.now() - start < 5000, 'interruption never hangs on the network');
  assert.ok(bridgeCalls(calls).some(c => c.path === '/session/ses_i/interrupt'));
});

// ------------------------------------------------------------ Android supervisor / security static audit

test('the supervisor keeps loopback binding, framed auth and the pinned binary checksum', () => {
  assert.match(kt, /PORT = 18764/);
  assert.match(kt, /http:\/\/127\.0\.0\.1:\$PORT/);
  assert.match(kt, /"x-ag" \+ token \+ "_9qx"/);
  assert.match(kt, /SecureRandom\(\)/);
  assert.match(kt, /BIN_SHA256 = "1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014"/);
  assert.match(kt, /MessageDigest\.getInstance\("SHA-256"\)/);
  assert.match(kt, /sha256sum/);
  assert.match(kt, /mv -f/); // atomic staged-binary install
  assert.doesNotMatch(kt, /autoApprove|bypassPermissions/);
});

test('workspace and token reconciliation are real, and workspace switches are gated', () => {
  assert.match(kt, /KEY_WORKSPACE = "bridge_workspace"/);
  assert.match(kt, /csrf_token\.txt/);
  assert.match(kt, /probe\.optInt\("status"\) != 401\) return/);
  assert.match(kt, /Cannot switch workspace while agent tasks are running/);
  assert.match(kt, /if \(runningWorkspace\.isNotBlank\(\) && runningWorkspace != workspace\)/);
  assert.match(kt, /prefs\.edit\(\)\.putString\(KEY_WORKSPACE, workspace\)/);
});

test('multi-session subscriptions, generations and graceful stop are implemented', () => {
  assert.match(kt, /ConcurrentHashMap<String, Boolean>\(\)/);
  assert.match(kt, /fun startEvents\(sessionId: String\)/);
  assert.match(kt, /fun stopEvents\(sessionId: String\? = null\)/);
  assert.match(kt, /eventGeneration\+\+/);
  assert.match(kt, /generation == eventGeneration/);
  assert.match(kt, /"\/api\/shutdown"/);
  assert.match(kt, /Bridge is still reachable after stop/);
  assert.match(main, /antiGemBridge\.stopEvents\(body\.optString\("sessionId", ""\)\)/);
  assert.match(main, /antiGemBridge\.eventListener = null/);
});

test('OpenCode path guard rejects raw and encoded traversal, not just bad prefixes', () => {
  for (const marker of [
    'fun safeOpenCodePath', 'URI(path)', 'URLDecoder.decode',
    'it == ".." || it == "."', 'isISOControl', 'uri.isAbsolute'
  ]) assert.ok(kt.includes(marker), 'missing path-guard check: ' + marker);
  assert.match(kt, /if \(!safeOpenCodePath\(path\)\) return JSONObject\(\)/);
});

test('GPL corresponding-source archive includes every modified integration source', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:11|12|13|14|15|16|17|18|19|20|21|22|23|24|25)-GPL-source\.zip/);
  assert.match(gradle, /AndroidAntiGemOpenCodeBridge\.kt/);
  assert.match(gradle, /MainActivity\.kt/);
  assert.match(gradle, /ANTIGEM-CODESPACE-CAPABILITY-MATRIX\.md/);
  assert.match(js, /bridge\.event-stream\.closed/);
  assert.doesNotMatch(js, /\bfake\b|mock response|fabricated/i);
});
