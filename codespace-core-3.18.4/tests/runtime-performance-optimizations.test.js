'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const gitSource = read('codespace-core-3.18.4/src-js/20-git-permissions.js');
const editorSource = read('codespace-core-3.18.4/src-js/15-editor.js');
const activitySource = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const splashSource = read('codespace-core-3.18.4/src-js/21-palette-attachments.js');
const terminalSource = read('codespace-core-3.18.4/src-js/17-terminal.js');
const mainActivity = read('app/src/main/java/com/codespace/android/MainActivity.kt');

function between(source, start, end) {
  const a = source.indexOf(start);
  const b = source.indexOf(end, a + start.length);
  assert.ok(a >= 0 && b > a, `could not extract ${start}`);
  return source.slice(a, b);
}

test('Git status poll uses a slower idle cadence and cancels while the document is hidden', async () => {
  const block = between(gitSource, 'const GIT_REFRESH_IDLE_MS', '/* ================= permissions panel');
  const timers = [];
  const listeners = new Map();
  let activeView = false;
  let refreshes = 0;
  const context = {
    document: {
      hidden: false,
      addEventListener(name, callback) { listeners.set(name, callback); }
    },
    B: { ok: true, info: { root: '/workspace' } },
    ctrl: false,
    viewOpen: () => activeView,
    gitRefresh: async () => { refreshes++; },
    setTimeout(callback, delay) { const timer = { callback, delay, cleared: false }; timers.push(timer); return timer; },
    clearTimeout(timer) { if (timer) timer.cleared = true; }
  };
  vm.createContext(context);
  vm.runInContext(block, context);
  assert.equal(timers.at(-1).delay, 30000, 'closed Git panel should use the 30-second cadence');
  await timers.at(-1).callback();
  assert.equal(refreshes, 1);
  assert.equal(timers.at(-1).delay, 30000);

  activeView = true;
  listeners.get('visibilitychange')();
  assert.equal(refreshes, 2, 'returning to the foreground with Git open should refresh immediately');
  assert.equal(timers.at(-1).delay, 12000, 'open Git panel should use the 12-second cadence');

  const pending = timers.at(-1);
  context.document.hidden = true;
  listeners.get('visibilitychange')();
  assert.equal(pending.cleared, true, 'hidden document should cancel the pending poll');
  assert.equal(vm.runInContext('gitRefreshTimer', context), null);
});

test('opening the Git panel switches polling to the active cadence', () => {
  assert.match(activitySource, /if \(v === 'git'\) \{ gitRefresh\(\); if \(typeof scheduleGitRefresh === 'function'\) scheduleGitRefresh\(12000\); \}/);
  assert.doesNotMatch(gitSource, /setInterval\(\(\) => \{ if \(B\.ok && B\.info && B\.info\.root && !document\.hidden && !ctrl\) gitRefresh\(\); \}, 8000\)/);
});

test('inactive Android browser panel skips geometry reads and native bounds IPC', () => {
  const fn = between(editorSource, 'function syncAndroidBrowserBounds()', 'function syncIntegratedBrowserBounds()');
  const calls = [];
  let geometryReads = 0;
  let snapshotClears = 0;
  const context = {
    ANDROID_NATIVE_BROWSER: true,
    lastAndroidSync: { x: 1, y: 2, width: 300, height: 200, visible: false, valid: false },
    browserPanelActive: () => false,
    browserOverlayOpen: () => false,
    visibleBrowserRect: () => { geometryReads++; throw new Error('geometry should not be read'); },
    clearNativeSnapshot: () => { snapshotClears++; },
    window: { CodeSpaceNative: { setBrowserBounds: (...args) => calls.push(args) } },
    $: () => ({})
  };
  vm.createContext(context);
  const run = new vm.Script(`(${fn})`).runInContext(context);
  run();
  assert.equal(geometryReads, 0);
  assert.equal(calls.length, 0, 'already-hidden native browser should not receive redundant bounds IPC');
  assert.equal(snapshotClears, 1);

  context.lastAndroidSync = { x: 4, y: 5, width: 300, height: 200, visible: true, valid: true };
  run();
  assert.deepEqual(calls, [[4, 5, 300, 200, false]], 'closing an active browser panel should hide it once');
  assert.equal(context.lastAndroidSync.visible, false);
  assert.equal(context.lastAndroidSync.valid, false);
  run();
  assert.equal(calls.length, 1, 'subsequent inactive ticks should not repeat IPC');
  assert.equal(geometryReads, 0);
});

test('Android native browser pauses background tabs and resumes the selected tab', () => {
  assert.match(mainActivity, /if \(i == index\)\s*\{\s*runCatching \{ w\.onResume\(\) \}/);
  assert.match(mainActivity, /else\s*\{\s*w\.visibility = View\.GONE\s*runCatching \{ w\.onPause\(\) \}/);
  assert.match(mainActivity, /override fun onPause\(\)[\s\S]*?browserTabs\.forEach \{ web -> runCatching \{ web\.onPause\(\) \} \}/);
  assert.match(mainActivity, /override fun onResume\(\)[\s\S]*?browserTabs\.forEachIndexed \{ index, web ->[\s\S]*?if \(index == activeTab\) runCatching \{ web\.onResume\(\) \}/);
});

test('startup splash no longer imposes the former 3.6-second wait', () => {
  assert.match(splashSource, /else setTimeout\(closeCodeSpaceSplash, 1200\)/);
  assert.doesNotMatch(splashSource, /closeCodeSpaceSplash, 3600/);
});



test('workflow polling backs off when idle, speeds up for running sessions, and pauses in background', async () => {
  const block = between(terminalSource, 'const WF_REFRESH_IDLE_MS', 'wfHistoryRender();');
  const timers = [];
  const listeners = new Map();
  const context = {
    document: {
      hidden: false,
      addEventListener(name, callback) { listeners.set(name, callback); }
    },
    WF_HAS_RUNNING_SESSIONS: false,
    refreshWorkflow: async () => null,
    setTimeout(callback, delay) { const timer = { callback, delay, cleared: false }; timers.push(timer); return timer; },
    clearTimeout(timer) { if (timer) timer.cleared = true; },
    wfHistoryRender() {}
  };
  vm.createContext(context);
  vm.runInContext(block, context);
  assert.equal(timers.at(-1).delay, 15000, 'keep the initial refresh delay unchanged');

  await timers.at(-1).callback();
  assert.equal(timers.at(-1).delay, 30000, 'idle workflow should poll every 30 seconds');

  context.WF_HAS_RUNNING_SESSIONS = true;
  await timers.at(-1).callback();
  assert.equal(timers.at(-1).delay, 20000, 'active workflow should poll every 20 seconds');

  const pending = timers.at(-1);
  context.document.hidden = true;
  listeners.get('visibilitychange')();
  assert.equal(pending.cleared, true, 'backgrounding should cancel the pending timer');
  assert.equal(vm.runInContext('WF_REFRESH_TIMER', context), null);
});

test('workflow status renderer skips identical DOM rebuilds', () => {
  const block = between(terminalSource, 'let WF_LAST_RENDER_SIGNATURE = null;', 'async function refreshWorkflow()');
  let rebuilds = 0;
  const host = {
    querySelectorAll() { return { forEach() { rebuilds++; } }; },
    insertBefore() {}
  };
  const summary = { textContent: '' };
  const context = {
    WF_LAST_RENDER_SIGNATURE: null,
    WF_HAS_RUNNING_SESSIONS: false,
    $: id => id === 'devWorkflow' ? host : id === 'wfSummary' ? summary : {},
    document: { createElement: () => ({ appendChild() {}, addEventListener() {}, dataset: {}, className: '' }) },
    URL: class { constructor(value) { this.host = value; } },
    showTerminal() {}
  };
  vm.createContext(context);
  vm.runInContext(block + '\nthis.renderWorkflow = renderWorkflow;', context);
  const status = { sessions: [{ id: '1', name: 'shell', running: true, urls: [] }] };
  context.renderWorkflow(status);
  context.renderWorkflow(status);
  assert.equal(rebuilds, 1, 'unchanged workflow snapshots should not replace their DOM chips');
  assert.equal(vm.runInContext('WF_HAS_RUNNING_SESSIONS', context), true);
});
