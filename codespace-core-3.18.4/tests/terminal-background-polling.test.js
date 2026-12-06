'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..', '..');
const canonical = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/17-terminal.js'), 'utf8');
const standalone = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/17-terminal.js'), 'utf8');

function between(source, start, end) {
  const a = source.indexOf(start);
  const b = source.indexOf(end, a + start.length);
  assert.ok(a >= 0 && b > a, `could not extract ${start}`);
  return source.slice(a, b);
}
function makeRuntime(source, standaloneMode = false) {
  const state = {
    list: [], active: 'term-1', since: { 'term-1': 0 }, text: {},
    timer: 11, listTimer: 12, streams: new Map(), xterms: new Map(), pollBusy: false,
    pollGeneration: 0, pollAbort: null
  };
  const ctx = {
    T: state,
    B: { ok: true },
    L: { bridgeUrl: 'codespace-native://local' },
    document: { hidden: false, addEventListener() {} },
    AbortController,
    Date,
    Map,
    setTimeout: () => 21,
    clearTimeout: () => {},
    setInterval: () => 22,
    clearInterval: () => {},
    $: id => id === 'termPanel' ? { hidden: false } : {},
    drawTermTabs() {}, drawTermOut() {}, stripAnsi(value) { return String(value); },
    queueTermOutput(id, data) { ctx.output.push({ id, data }); },
    output: [],
    calls: [],
    scheduled: [],
    refreshTerms: () => Promise.resolve(),
    scheduleTermPoll(delay) { ctx.scheduled.push(delay); },
    bcall: null
  };
  const poll = standaloneMode
    ? between(source, 'async function termPoll()', 'function connectTermStream')
    : between(source, 'async function termPoll()', 'function scheduleTermPoll');
  const cancel = between(source, 'function cancelTermPoll()', '/* Stops polling and hides the panel.');
  const visibility = between(source, 'function syncTermPollingVisibility()', "document.addEventListener('visibilitychange', syncTermPollingVisibility)");
  vm.createContext(ctx);
  vm.runInContext(`${poll}\n${cancel}\n${visibility}`, ctx);
  return ctx;
}

// Source-level safeguards: both Android delivery paths must pause timers, abort an active read,
// retain the incremental cursor, and guard against overlapping reads.
test('canonical local terminal pauses timers and invalidates/cancels active reads while hidden', () => {
  assert.match(canonical, /if \(document\.hidden \|\| T\.pollBusy \|\| \$\('termPanel'\)\.hidden/);
  assert.match(canonical, /bcall\('\/term\/read', \{ id, since: T\.since\[id\] \|\| 0 \}, controller\.signal\)/);
  assert.match(canonical, /function cancelTermPoll\(\)[\s\S]*?T\.pollGeneration\+\+[\s\S]*?T\.pollAbort\.abort\(\)/);
  assert.match(canonical, /since: T\.since\[id\] \|\| 0/);
  assert.match(canonical, /T\.since\[id\] = r\.next/);
  const show = between(canonical, 'function showTerminal(', '// Invalidate any in-flight snapshot');
  assert.match(show, /if \(!document\.hidden\) \{\s*if \(!T\.listTimer\)/);
});

test('canonical terminal runtime aborts in-flight read, preserves cursor, and resumes immediately', async () => {
  const ctx = makeRuntime(canonical);
  let firstSignal;
  let resolveFirst;
  ctx.bcall = (pathname, body, signal) => {
    ctx.calls.push({ pathname, body, signal });
    firstSignal = signal;
    return new Promise(resolve => { resolveFirst = resolve; });
  };
  const first = ctx.termPoll();
  assert.equal(ctx.T.pollBusy, true);
  assert.equal(ctx.calls.length, 1);

  ctx.document.hidden = true;
  ctx.syncTermPollingVisibility();
  assert.equal(firstSignal.aborted, true);
  assert.equal(ctx.T.pollBusy, false);
  assert.equal(ctx.T.since['term-1'], 0, 'aborted snapshot must not advance the cursor');
  assert.equal(ctx.T.timer, null);
  assert.equal(ctx.T.listTimer, null);

  // Simulate a native implementation that still completes work after JS cancellation. Its late
  // response must be ignored because the generation was invalidated.
  resolveFirst({ data: 'stale', next: 5, exited: false });
  await first;
  assert.deepEqual(ctx.output, []);
  assert.equal(ctx.T.since['term-1'], 0);

  ctx.document.hidden = false;
  ctx.syncTermPollingVisibility();
  await Promise.resolve();
  assert.deepEqual(ctx.scheduled, [0]);
  assert.notEqual(ctx.T.listTimer, null);

  ctx.bcall = async (pathname, body, signal) => {
    ctx.calls.push({ pathname, body, signal });
    return { data: 'fresh-output', next: 12, exited: false };
  };
  await ctx.termPoll();
  assert.equal(ctx.calls.at(-1).body.since, 0, 'resume must reread from the last acknowledged offset');
  assert.equal(ctx.T.since['term-1'], 12);
  assert.deepEqual(ctx.output, [{ id: 'term-1', data: 'fresh-output' }]);
  assert.equal(ctx.T.pollBusy, false);
});

test('late completion from an old poll cannot clear a newer poll busy state', async () => {
  const ctx = makeRuntime(canonical);
  const pending = [];
  ctx.bcall = (pathname, body, signal) => new Promise(resolve => pending.push({ resolve, body, signal }));
  const first = ctx.termPoll();
  ctx.document.hidden = true;
  ctx.syncTermPollingVisibility();
  ctx.document.hidden = false;
  ctx.syncTermPollingVisibility();
  await Promise.resolve();
  const second = ctx.termPoll();
  assert.equal(pending.length, 2);
  pending[0].resolve({ data: 'old', next: 3, exited: false });
  await first;
  assert.equal(ctx.T.pollBusy, true, 'old finalizer must not release the newer poll lock');
  pending[1].resolve({ data: 'new', next: 4, exited: false });
  await second;
  assert.equal(ctx.T.pollBusy, false);
  assert.equal(ctx.T.since['term-1'], 4);
  assert.deepEqual(ctx.output, [{ id: 'term-1', data: 'new' }]);
});

test('standalone Android terminal has single-flight, abort, pause and resume safeguards', () => {
  assert.ok(standalone.includes("if (document.hidden || T.pollBusy || $('termPanel').hidden"));
  assert.ok(standalone.includes("bcall('/term/read', { id, since: T.since[id] || 0 }, controller.signal)"));
  assert.ok(standalone.includes('clearTimeout(T.timer); clearInterval(T.listTimer); T.timer = T.listTimer = null; cancelTermPoll();'));
  assert.ok(standalone.includes('T.timer = setTimeout(async () => { T.timer = null; await termPoll(); scheduleTermPoll(T.pollDelay || 600); }, delay)'));
  assert.ok(standalone.includes('refreshTerms().then(() => { if (document.hidden) return; if (!T.list.length) newTerm(); else { termPoll();'));
  const show = between(standalone, 'function showTerminal(', 'function cancelTermPoll');
  assert.match(show, /if \(!document\.hidden\) \{[\s\S]*if \(!T\.listTimer\) \{ scheduleTermPoll\(0\); T\.listTimer = setInterval\(refreshTerms, 8000\)/);
});
test('standalone terminal runtime prevents overlapping interval polls', async () => {
  const ctx = makeRuntime(standalone, true);
  let resolveRead;
  ctx.bcall = () => new Promise(resolve => { resolveRead = resolve; });
  const first = ctx.termPoll();
  await ctx.termPoll();
  assert.equal(ctx.T.pollBusy, true);
  assert.equal(typeof resolveRead, 'function');
  resolveRead({ data: 'once', next: 4, exited: false });
  await first;
  assert.equal(ctx.T.since['term-1'], 4);
  assert.equal(ctx.T.pollBusy, false);
});

test('Android terminal reads are offset snapshots, so an aborted read can be retried without consuming output', () => {
  const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
  const snapshot = between(activity, 'private fun terminalSnapshot(', 'private fun localTerminalRead(');
  assert.match(snapshot, /val absoluteNext = session\.baseOffset \+ session\.output\.length/);
  assert.match(snapshot, /session\.output\.substring\(localStart\)/);
  assert.match(snapshot, /put\("next", absoluteNext\)/);
  assert.doesNotMatch(snapshot, /session\.output\.(delete|setLength|clear)\(/);
});

test('background task and sandbox watchers do not make hidden-app bridge requests', () => {
  const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/03-bridge-client.js'), 'utf8');
  assert.match(bridge, /async function taskWatchTick\(\)\s*\{\s*if \(document\.hidden\) return;/);
  assert.match(bridge, /async function sandboxWatchTick\(\)\s*\{\s*if \(document\.hidden\) return;/);
  assert.match(bridge, /setInterval\(taskWatchTick, 4000\)/);
  assert.match(bridge, /setInterval\(sandboxWatchTick, 5000\)/);
  const standaloneBridge = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/03-bridge-client.js'), 'utf8');
  assert.match(standaloneBridge, /async function taskWatchTick\(\)\s*\{\s*if \(document\.hidden\) return;/);
  assert.match(standaloneBridge, /async function sandboxWatchTick\(\)\s*\{\s*if \(document\.hidden\) return;/);
});
