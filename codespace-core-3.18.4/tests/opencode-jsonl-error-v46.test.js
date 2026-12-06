'use strict';
/* v46 regression tests — Android-local OpenCode CLI JSONL ERROR HANDLING + provider-error lifecycle.
 *
 * Root cause addressed here: `opencode run --format json` emits STRUCTURED error events on stdout
 * (confirmed on device): {"type":"error","error":{"type":"provider.free-limit","message":"Free usage
 * limit reached.","status":429,"retryAfterMs":26922000}}. v45's parser only understood text/tool
 * events, so a terminal provider error produced NO assistant text and the run appeared to hang at
 * "Starting OpenCode CLI". v46 captures the structured error SEPARATELY from assistant text, stops
 * waiting for text, terminates only that session's process, waits for its exit, returns the
 * structured error, clears loading, and shows an actionable provider message — while never rotating
 * credentials for an account-wide free limit.
 *
 * These tests EXECUTE the real src-js parser + lifecycle (runOpenCodeAndroidLocalOnce /
 * runOpenCodeAndroidLocal / runOpenCodeChat) through the real DOM harness. Scenarios [1]..[15].
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { buildComposer, getEl } = require('./helpers/composer-dom.cjs');

const CORE = path.join(__dirname, '..');
const APP = path.join(CORE, '..');
const RT = fs.readFileSync(path.join(APP, 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'AndroidOpenCodeRuntime.kt'), 'utf8');
const MA = fs.readFileSync(path.join(APP, 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'MainActivity.kt'), 'utf8');
const REMOTE = 'https://render.example';

const sleep = ms => new Promise(r => setTimeout(r, ms));
const line = obj => JSON.stringify(obj) + '\n';
const FREE_LIMIT = line({ type: 'error', error: { type: 'provider.free-limit', message: 'Free usage limit reached.', status: 429, retryAfterMs: 26922000 } });

function androidComposer(opts = {}) {
  return buildComposer(Object.assign({
    statusMode: 'OK', bridgeUrl: REMOTE, fetchImpl: async () => { throw new Error('network disabled'); },
    nativeHasLocalWorkspace: true,
    nativeWorkspaceState: { ok: true, available: true, platform: 'android', kind: 'saf', root: 'saf://x', posixPath: '/storage/emulated/0/proj' }
  }, opts));
}
function ready(h) { h.api.setStatus({ termuxState: 'OK', installed: true, runtimeKind: 'TERMUX', version: '2.3.0' }); }
function errors() { return getEl('chat').children.filter(c => c.classList && c.classList.contains('errmsg')).map(c => c.textContent); }
function notes() { return getEl('chat').children.filter(c => c.classList && c.classList.contains('note')).map(c => c.textContent); }
function runReply(sessionId) { return { ok: true, sessionId, state: 'STARTING', timeoutMs: 1800000 }; }
/* A live read followed by a terminal exit — the shape the native layer produces after v46 cancel. */
function errorQueue(payload) {
  return [
    { data: payload, next: payload.length, exited: false, started: true, state: 'RUNNING', pid: '4242' },
    { data: '', next: payload.length, exited: true, code: 130, state: 'CANCELLED', started: true, pid: '4242' }
  ];
}

/* ============================ structured parser ============================ */

test('v46 [1]: a provider.free-limit 429 event is parsed into a structured error (type/status/retry)', () => {
  const h = androidComposer();
  const pe = h.api.normalizeProviderError({ type: 'error', error: { type: 'provider.free-limit', message: 'Free usage limit reached.', status: 429, retryAfterMs: 26922000 } }, {});
  assert.equal(pe.type, 'provider.free-limit');
  assert.equal(pe.status, 429);
  assert.equal(pe.retryAfterMs, 26922000);
  assert.match(pe.message, /free usage limit/i);
});

test('v46 [2]: error.response.body and a part-shaped error are also understood', () => {
  const h = androidComposer();
  const a = h.api.normalizeProviderError({ type: 'error', error: { type: 'http_error', status: 500, response: { body: '{"detail":"upstream down"}' } } }, {});
  assert.match(a.body, /upstream down/);
  const b = h.api.normalizeProviderError({ type: 'error', part: { type: 'error', error: { type: 'model_not_found', message: 'no such model' } } }, { type: 'error', error: { type: 'model_not_found', message: 'no such model' } });
  assert.equal(b.type, 'model_not_found');
});

test('v46: looksLikeQuotaFailure inspects STRUCTURED errors, not only stderr/text', () => {
  const h = androidComposer();
  assert.equal(h.api.looksLikeQuotaFailure({ exitCode: -1, providerError: { type: 'provider.free-limit', status: 429 } }), true);
  assert.equal(h.api.looksLikeQuotaFailure({ exitCode: -1, providerError: { type: 'rate_limit', status: 429 } }), true);
  assert.equal(h.api.looksLikeQuotaFailure({ exitCode: -1, providerError: { type: 'billing', message: 'insufficient credits' } }), true);
  assert.equal(h.api.looksLikeQuotaFailure({ exitCode: 0 }), false);
  assert.equal(h.api.looksLikeQuotaFailure({ exitCode: 1, stderr: 'Unrecognized flag --dir' }), false);
});

test('v48: launch diagnostics redact MCP, bearer, API-key and prompt values', () => {
  assert.match(RT, /fun redactDiagnosticSecrets\(message: String\)/);
  assert.match(RT, /fun redactLaunchCommand\(command: String\)/);
  assert.match(RT, /CODESPACE_MCP_TOKEN/);
  assert.match(RT, /Bearer/);
  assert.match(RT, /api\[_-\]\?key/);
  assert.match(RT, /<prompt hidden>/);
  assert.match(RT, /val redacted = redactLaunchCommand\(command\)/);
  assert.match(RT, /val safeMessage = redactDiagnosticSecrets\(message\)/, 'all diagnostic sinks sanitize messages centrally');
  assert.ok(RT.includes('Log.i(TAG, "$DIAG_PREFIX $safeMessage")'));
  assert.ok(RT.includes('f.appendText("[$ts] $safeMessage\\n")'));
});

test('v46: formatProviderError is actionable, preserves the exact type + retry delay, never raw JSON', () => {
  const h = androidComposer();
  const msg = h.api.formatProviderError({ type: 'provider.free-limit', message: 'Free usage limit reached.', status: 429, retryAfterMs: 26922000 });
  assert.match(msg, /free usage limit/i);
  assert.match(msg, /provider\.free-limit/);
  assert.match(msg, /7h 29m/, 'the retry delay must be preserved in human form');
  assert.doesNotMatch(msg, /^\s*\{/, 'the provider error JSON must not be shown verbatim');
  assert.equal(h.api.humanDuration(26922000), '7h 29m');
});

/* ============================ lifecycle: terminal provider errors ============================ */

test('v46 [1] free-limit: structured error is returned, text is never the error JSON, CLI is stopped', async () => {
  const h = androidComposer({ runReply: runReply('ses_fl'), runReadQueue: errorQueue(FREE_LIMIT) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.type, 'provider.free-limit');
  assert.equal(res.providerError.status, 429);
  assert.equal(res.providerError.retryAfterMs, 26922000);
  assert.equal(res.state, 'FAILED');
  assert.doesNotMatch(String(res.text || ''), /provider\.free-limit/, 'provider error JSON must never be rendered as the answer');
  assert.ok(h.harness.nativeCalls.includes('/opencode/run/cancel'), 'a live CLI must be terminated for this session');
});

test('v46 [2] HTTP 429: captured and returned with the status', async () => {
  const payload = line({ type: 'error', error: { type: 'rate_limit', message: 'Too many requests', status: 429 } });
  const h = androidComposer({ runReply: runReply('ses_429'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.status, 429);
  assert.match(res.providerError.type, /rate_limit/);
});

test('v46 [3] auth error: captured and formatted as a credentials problem', async () => {
  const payload = line({ type: 'error', error: { type: 'auth_error', message: 'Invalid API key', status: 401 } });
  const h = androidComposer({ runReply: runReply('ses_auth'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.status, 401);
  assert.match(h.api.formatProviderError(res.providerError), /credentials/i);
});

test('v46 [4] model unavailable: captured and formatted as a model-availability problem', async () => {
  const payload = line({ type: 'error', error: { type: 'model_not_found', message: 'no such model', status: 404 } });
  const h = androidComposer({ runReply: runReply('ses_m404'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.status, 404);
  assert.match(h.api.formatProviderError(res.providerError), /not available/i);
});

test('v46 [5] network error: a plain error event (no status) is still captured', async () => {
  const payload = line({ type: 'error', error: { message: 'fetch failed: connection reset' } });
  const h = androidComposer({ runReply: runReply('ses_net'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.ok(res.providerError, 'a status-less error event must still be a terminal error');
  assert.match(res.providerError.message, /connection reset/);
});

test('v48: retry event carrying an error is non-terminal and allows OpenCode retry to finish', async () => {
  const retry = line({ type: 'retry', error: { type: 'provider.transport', message: 'ECONNRESET', status: 200, retryAfterMs: 1200 }, retryAfterMs: 1200 });
  const answer = line({ type: 'text', part: { type: 'text', text: 'Recovered after retry', messageID: 'm_retry', id: 'p_retry' } });
  const h = androidComposer({
    runReply: runReply('ses_retry'),
    runReadQueue: [
      { data: retry, next: retry.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
      { data: answer, next: retry.length + answer.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
      { data: '', next: retry.length + answer.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
    ]
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError, null, 'retry metadata must not become a terminal provider error');
  assert.equal(res.text, 'Recovered after retry');
  assert.equal(res.exitCode, 0);
  assert.ok(!h.harness.nativeCalls.includes('/opencode/run/cancel'), 'CodeSpace must not cancel OpenCode while it retries');
});

test('v46 [6] normal text: no provider error is produced and the answer is parsed', async () => {
  const payload = line({ type: 'text', part: { type: 'text', text: 'Hello world', messageID: 'm1', id: 'p1' } });
  const h = androidComposer({
    runReply: runReply('ses_ok'),
    runReadQueue: [
      { data: payload, next: payload.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
      { data: '', next: payload.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
    ]
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError, null);
  assert.equal(res.text, 'Hello world');
  assert.equal(res.exitCode, 0);
});

test('v46 [7] tool event: ignored for text and does not create a provider error', async () => {
  const payload = line({ type: 'tool', part: { type: 'tool', tool: 'bash' } });
  const h = androidComposer({
    runReply: runReply('ses_tool'),
    runReadQueue: [
      { data: payload, next: payload.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
      { data: '', next: payload.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
    ]
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError, null);
  assert.equal(String(res.text || '').trim(), '');
  assert.equal(res.exitCode, 0);
});

test('v46 [8] mixed text + error: the error wins and is never rendered as the answer', async () => {
  const payload = line({ type: 'text', part: { type: 'text', text: 'partial', messageID: 'm1', id: 'p1' } }) + FREE_LIMIT;
  const h = androidComposer({ runReply: runReply('ses_mix'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.ok(res.providerError, 'the terminal error must be reported even after partial text');
  assert.doesNotMatch(String(res.text || ''), /free-limit/);
});

test('v46 [9] error + exit in the same read: no cancel is issued, the error is still returned', async () => {
  const h = androidComposer({
    runReply: runReply('ses_err_exit'),
    runReadReply: { data: FREE_LIMIT, next: FREE_LIMIT.length, exited: true, code: 1, state: 'FAILED', started: true, pid: '9' }
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.type, 'provider.free-limit');
  assert.ok(!h.harness.nativeCalls.includes('/opencode/run/cancel'), 'an already-exited CLI must not be cancelled again');
});

test('v46 [10] error while the CLI is alive: only this session is cancelled, then the exit is awaited', async () => {
  const payload = line({ type: 'error', error: { type: 'provider.error', message: 'boom' } });
  const h = androidComposer({ runReply: runReply('ses_alive'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.ok(h.harness.nativeCalls.includes('/opencode/run/cancel'));
  assert.equal(res.providerError.type, 'provider.error');
  assert.equal(res.exitCode, 130, 'the awaited exit result is surfaced');
});

/* ============================ lifecycle: timeout, silence, cleanup ============================ */

test('v46 [11] user cancellation: Stop aborts the loop and cancels only this session', async () => {
  const h = androidComposer({
    runReply: runReply('ses_c'),
    runReadQueue: [
      { data: '', next: 0, exited: false, started: true, state: 'RUNNING', pid: '2' },
      { data: '', next: 0, exited: false, started: true, state: 'RUNNING', pid: '2' },
      { data: '', next: 0, exited: false, started: true, state: 'RUNNING', pid: '2' }
    ]
  });
  ready(h);
  const ac = new AbortController();
  h.api.setCtrl(ac);
  const p = h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  setTimeout(() => ac.abort(), 25);
  await assert.rejects(() => p, /Abort/i);
  assert.ok(h.harness.nativeCalls.includes('/opencode/run/cancel'), 'Stop must reach the native cancel for this session');
});

test('v46 [12] timeout: a timed-out run is reported as TIMED_OUT (never left hanging)', async () => {
  const h = androidComposer({
    runReply: runReply('ses_to'),
    runReadReply: { data: '', next: 0, exited: true, code: 124, state: 'TIMED_OUT', started: true, pid: '7', stderr: 'CODESPACE_TIMEOUT: stopped.' }
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.exitCode, 124);
  assert.equal(res.timedOut, true);
  assert.equal(res.state, 'TIMED_OUT');
});

test('v46 [13] silent live run: empty chunks keep polling until the real exit (no hang, no fabricated text)', async () => {
  const h = androidComposer({
    runReply: runReply('ses_silent'),
    runReadQueue: [
      { data: '', next: 0, exited: false, started: true, state: 'RUNNING', pid: '5' },
      { data: '', next: 0, exited: false, started: true, state: 'RUNNING', pid: '5' },
      { data: '', next: 0, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '5' }
    ]
  });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocalOnce('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.exitCode, 0);
  assert.equal(String(res.text || '').trim(), '');
  assert.ok(h.harness.nativeCalls.filter(c => c === '/opencode/run/read').length >= 3, 'the run must keep being polled');
});

test('v46 [13] the native runtime exposes safe process/output diagnostics + per-run files + cleanup', () => {
  assert.match(RT, /fun probeSession/, 'a live-run probe exists for the zero-byte investigation');
  assert.match(RT, /wchan/, 'the probe reports the kernel wait channel');
  assert.match(RT, /task\/\$1\/children|task\/\$p\/children/, 'the process tree is enumerated');
  assert.match(RT, /sinceOutputMs/, 'time since the last output is reported');
  assert.match(RT, /val runId: String/, 'each run has its own id');
  assert.match(RT, /"\$runId\.out"/, 'run files are namespaced per run so an old run cannot overwrite a new one');
  assert.match(RT, /fun cleanupStaleRuns|cleanupStaleRuns\(/, 'stale run files are cleaned up');
  assert.match(RT, /fun cleanupRunFiles|cleanupRunFiles\(/, 'finished runs are cleaned up');
  assert.match(RT, /NO_OUTPUT_DIAG_MS/, 'a silent live run logs its real state');
  assert.match(MA, /"\/opencode\/run\/probe"/, 'MainActivity routes the probe endpoint');
  assert.match(MA, /fun probeSession|probeSession\(/, 'MainActivity can reach the probe');
});

/* ============================ account-wide quota: never rotate ============================ */

test('v46 [14] account-wide free limit: credentials are NOT rotated (a second key cannot restore quota)', async () => {
  const h = androidComposer({ runReply: runReply('ses_norot'), runReadQueue: errorQueue(FREE_LIMIT) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocal('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(res.providerError.type, 'provider.free-limit');
  assert.ok(!h.harness.nativeCalls.includes('/opencode/keys/rotate'), 'must not rotate keys for an account-wide free limit');
  assert.ok(errors().some(t => /account/i.test(t) && /not restore quota|no automatic key switch/i.test(t)), 'the user is told why no key switch happened');
  assert.equal(h.api.isAccountWideQuotaFailure(res), true);
});

test('v46 [14b] a per-key 429 (not account-wide) may still rotate once, then reports clearly', async () => {
  const payload = line({ type: 'error', error: { type: 'rate_limit', message: 'Too many requests', status: 429 } });
  const h = androidComposer({ runReply: runReply('ses_rot'), runReadQueue: errorQueue(payload) });
  ready(h);
  const res = await h.api.runOpenCodeAndroidLocal('hi', { openCodeSessionId: '', title: 't' });
  assert.equal(h.api.isAccountWideQuotaFailure(res), false);
  assert.ok(h.harness.nativeCalls.includes('/opencode/keys/rotate'), 'a non-account-wide rate limit may rotate to the next key');
  assert.ok(errors().length > 0, 'the outcome is reported to the user');
});

/* ============================ end-to-end chat UI ============================ */

test('v46 [15] the final provider error appears in the chat UI and loading is cleared', async () => {
  const h = androidComposer({ runReply: runReply('ses_ui'), runReadQueue: errorQueue(FREE_LIMIT) });
  ready(h);
  try { await h.api.runOpenCodeChat('do it', 'do it', ''); } catch (e) { /* DOM gaps are acceptable */ }
  await sleep(30);
  const es = errors();
  assert.ok(es.some(t => /provider error/i.test(t) && /free usage limit/i.test(t)), 'an actionable provider error must be shown in the chat');
  assert.ok(!h.harness.nativeCalls.includes('/opencode/keys/rotate'), 'the UI path must not rotate for an account-wide free limit');
});

/* ============================ diagnostics hygiene ============================ */

test('v46: no provider error event is ever merged into assistant text by the parser', () => {
  const src = fs.readFileSync(path.join(CORE, 'src-js', '19-activitybar-composer.js'), 'utf8');
  assert.match(src, /let providerError = null/);
  assert.match(src, /providerError = normalizeProviderError\(ev, part\)/);
  assert.match(src, /return;\n\s*\}\n\s*if \(typ === 'text'/);
  assert.match(src, /\[OPENCODE_EXEC_V44\]/);
});

test('v50: OpenCode step and tool lifecycle events produce readable live activity', async () => {
  const events = [
    { type: 'step_start', part: { type: 'step-start', messageID: 'm_live' } },
    { type: 'tool_use', part: { id: 'call_read_1', type: 'tool', tool: 'read', state: { status: 'running', input: { filePath: 'src/Main.kt' } } } },
    { type: 'tool_result', part: { id: 'call_read_1', type: 'tool', tool: 'read', state: { status: 'completed', input: { filePath: 'src/Main.kt' } } } },
    { type: 'step_finish', part: { type: 'step-finish', reason: 'tool-calls' } },
    { type: 'text', part: { type: 'text', text: 'Finished', messageID: 'm_live', id: 'p_live' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_live'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('chatPane'); getEl('chat');
  const res = await h.api.runOpenCodeAndroidLocalOnce('inspect project', { openCodeSessionId: '', title: 't' });
  assert.equal(res.text, 'Finished');
  const treeText = el => String(el.textContent || '') + (el.children || []).map(treeText).join(' ');
  const feed = treeText(getEl('maActivityFeed'));
  assert.match(feed, /started a new model step/i);
  assert.match(feed, /Reading src\/Main\.kt/i);
  assert.match(feed, /completed/i);
  assert.match(feed, /Model step finished/i);
});

test('v50: native OpenCode todowrite payload updates the existing task plan panel', async () => {
  const events = [
    { type: 'tool_use', part: { id: 'call_todo_1', type: 'tool', tool: 'todowrite', state: { status: 'running', input: { todos: [
      { content: 'Inspect source', status: 'completed' },
      { content: 'Implement progress events', status: 'in_progress' },
      { content: 'Run regression tests', status: 'pending' }
    ] } } } },
    { type: 'text', part: { type: 'text', text: 'Working', messageID: 'm_todo', id: 'p_todo' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_todo'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('planPanel'); getEl('planBtn'); getEl('chatPane'); getEl('chat');
  await h.api.runOpenCodeAndroidLocalOnce('make a plan', { openCodeSessionId: '', title: 't' });
  const panel = getEl('planPanel');
  assert.equal(panel.hidden, false);
  const treeText = el => String(el.textContent || '') + (el.children || []).map(treeText).join(' ');
  const panelText = treeText(panel);
  assert.match(panelText, /Inspect source/);
  assert.match(panelText, /Implement progress events/);
  assert.match(panelText, /Run regression tests/);
});


test('v50.1: documented CLI JSONL completed tool events render as completed rows, not live rows', async () => {
  const base = Date.now();
  const events = [
    { type: 'step_start', timestamp: base, sessionID: 'ses_cli_real', part: { id: 'prt_step_1', sessionID: 'ses_cli_real', messageID: 'msg_1', type: 'step-start' } },
    { type: 'tool_use', timestamp: base + 3100, sessionID: 'ses_cli_real', part: {
      id: 'prt_tool_1', callID: 'call_cli_1', messageID: 'msg_1', type: 'tool', tool: 'bash',
      state: { status: 'completed', input: { command: 'echo hello', description: 'Print hello' }, output: 'hello\\n', title: 'Print hello', metadata: { exit: 0 }, time: { start: base + 100, end: base + 3100 } }
    } },
    { type: 'step_finish', timestamp: base + 3200, sessionID: 'ses_cli_real', part: { type: 'step-finish', reason: 'tool-calls' } },
    { type: 'step_start', timestamp: base + 3300, sessionID: 'ses_cli_real', part: { id: 'prt_step_2', sessionID: 'ses_cli_real', messageID: 'msg_2', type: 'step-start' } },
    // Some CLI versions exit after the final text without a final step_finish.
    { type: 'text', timestamp: base + 3400, sessionID: 'ses_cli_real', part: { type: 'text', text: 'Done', messageID: 'msg_2', id: 'prt_text_2' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_cli_real'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('chatPane'); getEl('chat');
  const res = await h.api.runOpenCodeAndroidLocalOnce('inspect then answer', { openCodeSessionId: '', title: 't' });
  assert.equal(res.text, 'Done');
  const treeText = el => String(el.textContent || '') + (el.children || []).map(treeText).join(' ');
  const rows = Array.from(getEl('maActivityFeed').children || []);
  const rowText = rows.map(treeText).join(' ');
  assert.match(rowText, /Print hello · completed · 3s/i);
  assert.match(rowText, /Model step finished; tools may run next/i);
  assert.ok(rows.length >= 4, 'step, tool, and final step activity should be retained');
  assert.ok(rows.every(row => !String(row.className || '').includes('is-live')), 'no completed CLI event may leave an is-live row after process exit');
  assert.ok(rows.some(row => String(row.className || '').includes('is-ok')), 'completed rows should carry the success state');
});

test('v50.1: repeated running tool updates reuse one row and cancellation ends as skipped', async () => {
  const events = [
    { type: 'tool_use', part: { id: 'prt_live_1', callID: 'call_reuse_1', type: 'tool', tool: 'read', state: { status: 'running', input: { filePath: 'README.md' } } } },
    { type: 'tool_use', part: { id: 'prt_live_1', callID: 'call_reuse_1', type: 'tool', tool: 'read', state: { status: 'running', input: { filePath: 'README.md' } } } },
    { type: 'tool_use', part: { id: 'prt_cancel_1', callID: 'call_cancel_1', type: 'tool', tool: 'bash', state: { status: 'cancelled', input: { command: 'long-running command' } } } },
    { type: 'text', part: { type: 'text', text: 'Stopped safely', messageID: 'm_cancel', id: 'p_cancel' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_cancel'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('chatPane'); getEl('chat');
  await h.api.runOpenCodeAndroidLocalOnce('test lifecycle', { openCodeSessionId: '', title: 't' });
  const rows = Array.from(getEl('maActivityFeed').children || []);
  const treeText = el => String(el.textContent || '') + (el.children || []).map(treeText).join(' ');
  const texts = rows.map(treeText);
  assert.equal(texts.filter(t => /Reading README\.md/.test(t)).length, 1, 'repeated running updates must not create duplicate rows');
  const cancelled = rows.find(row => /long-running command · cancelled/.test(treeText(row)));
  assert.ok(cancelled, 'cancelled tool should be visible');
  assert.ok(String(cancelled.className || '').includes('is-skip'), 'cancelled tool should use the skipped terminal state');
  assert.ok(rows.every(row => !String(row.className || '').includes('is-live')));
});

test('v50.1: cancelled plan items remain visible and are not misreported as completed', async () => {
  const events = [
    { type: 'tool_use', part: { id: 'prt_plan_cancel', callID: 'call_plan_cancel', type: 'tool', tool: 'update_plan', state: { status: 'completed', input: { steps: [
      { title: 'Finished work', status: 'completed' },
      { title: 'Abandoned work', status: 'cancelled' }
    ] } } } },
    { type: 'text', part: { type: 'text', text: 'Plan updated', messageID: 'm_plan_cancel', id: 'p_plan_cancel' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_plan_cancel'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('planPanel'); getEl('planBtn'); getEl('chatPane'); getEl('chat');
  await h.api.runOpenCodeAndroidLocalOnce('update plan', { openCodeSessionId: '', title: 't' });
  const treeText = el => String(el.textContent || '') + (el.children || []).map(treeText).join(' ');
  assert.equal(getEl('planPanel').hidden, false);
  assert.match(treeText(getEl('planPanel')), /Abandoned work/);
  assert.match(treeText(getEl('planPanel')), /Cancelled/);
  assert.equal(getEl('planPanel').querySelector('[data-status="cancelled"]')?.dataset.status, 'cancelled');
});

test('v50.1: native todo cancellation remains distinct and an explicit empty list clears the plan', async () => {
  const events = [
    { type: 'tool_use', part: { id: 'prt_todo_1', callID: 'call_todo_1', type: 'tool', tool: 'todowrite', state: { status: 'completed', input: { todos: [
      { content: 'Completed item', status: 'completed' },
      { content: 'Cancelled item', status: 'cancelled' }
    ] } } } },
    { type: 'tool_use', part: { id: 'prt_todo_2', callID: 'call_todo_2', type: 'tool', tool: 'todowrite', state: { status: 'completed', input: { todos: [] } } } },
    { type: 'text', part: { type: 'text', text: 'Plan cleared', messageID: 'm_todo_clear', id: 'p_todo_clear' } }
  ].map(line).join('');
  const h = androidComposer({ runReply: runReply('ses_todo_clear'), runReadQueue: [
    { data: events, next: events.length, exited: false, started: true, state: 'RUNNING', pid: '1' },
    { data: '', next: events.length, exited: true, code: 0, state: 'COMPLETED', started: true, pid: '1' }
  ] });
  ready(h);
  getEl('maActivityFeed'); getEl('maActivityPanel'); getEl('planPanel'); getEl('planBtn'); getEl('chatPane'); getEl('chat');
  await h.api.runOpenCodeAndroidLocalOnce('update todo list', { openCodeSessionId: '', title: 't' });
  assert.equal(getEl('planPanel').hidden, true, 'an explicit empty todo list must clear/hide a stale plan');
});

test('v50.1: CodeSpace update_plan MCP tool exposes the visible plan route without forcing OpenCode experimental config', () => {
  const tools = fs.readFileSync(path.join(CORE, 'src-js', '08-tools.js'), 'utf8');
  const bridge = fs.readFileSync(path.join(CORE, 'src-js', '09-browser-bridge.js'), 'utf8');
  const native = fs.readFileSync(path.join(APP, 'app', 'src', 'main', 'java', 'com', 'codespace', 'android', 'MainActivity.kt'), 'utf8');
  assert.match(tools, /prefer it over a separate native todo tool/i);
  assert.match(bridge, /call\.name === 'update_plan'/);
  assert.match(native, /opencode-config\.json/);
  assert.doesNotMatch(native, /put\("experimental"/i, 'do not overwrite user experimental config just to force native todo support');
});
