'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const root = __dirname;
const read = (rel) => fs.readFileSync(path.join(root, rel), 'utf8');
const uiPath = path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const ui = fs.readFileSync(uiPath, 'utf8');
const start = ui.indexOf('const ANDROID_LSP_RESTART_WINDOW_MS=');
const end = ui.indexOf('\nasync function androidLspEnsureSession', start);
if (start < 0 || end < 0) throw new Error('Could not locate crash-recovery policy helpers');
const policy = ui.slice(start, end) + `
globalThis.testApi={
  androidLspRecoveryState,androidLspRecoveryRecordCrash,androidLspRecoveryGate,
  androidLspRecoveryRecordStart,androidLspRecoveryMarkStable,androidLspStartPump,androidLspCrashRecovery
};`;
let checks = 0;
function ok(condition, message) {
  checks++;
  if (!condition) throw new Error(message);
}
async function settle() { await new Promise(resolve => setTimeout(resolve, 30)); }
async function main() {
  const context = {
    androidLspCrashRecovery: new Map(), androidLspPumps: new Map(), androidLspInit: new Map(),
    androidLspOpenDocs: new Set(['session001|src/a.js']),
    androidLspProgressTokens: new Map(), androidLspProcessedResponses: new Map(), androidLspProgressRender: () => {},
    androidLspDocumentVersions: new Map([['session001|src/a.js', 2]]),
    androidLspDocumentSnapshots: new Map([['session001|src/a.js', 'old']]),
    androidLspHandleServerMessage: async () => {}, sleep: async () => {},
    bcall: async () => ({ running: false }), $: () => ({ textContent: '' }),
    Date, Map, Set, Array, Number, String, Math, Infinity,
  };
  vm.runInNewContext(policy, context);
  const api = context.testApi;
  const t = 1_000_000;

  ok(api.androidLspRecoveryGate('python', t).allowed, 'First-ever startup should not be throttled');
  const initial = api.androidLspRecoveryRecordCrash('Python', 'sessionA', t);
  ok(initial && !api.androidLspRecoveryGate('python', t + 999).allowed, 'First restart must observe 1-second backoff');
  ok(api.androidLspRecoveryGate('python', t + 1000).allowed, 'First restart should be allowed after 1 second');
  api.androidLspRecoveryRecordStart('python', t + 1000);
  ok(!api.androidLspRecoveryGate('python', t + 5999).allowed, 'Second restart must observe 5-second backoff');
  api.androidLspRecoveryRecordCrash('python', 'sessionB', t + 6000);
  ok(api.androidLspRecoveryGate('python', t + 11000).allowed, 'Second restart should be allowed after 5 seconds');
  api.androidLspRecoveryRecordStart('python', t + 11000);
  api.androidLspRecoveryRecordCrash('python', 'sessionC', t + 11001);
  ok(!api.androidLspRecoveryGate('python', t + 26000).allowed, 'Third restart must observe 15-second backoff');
  ok(api.androidLspRecoveryGate('python', t + 26001).allowed, 'Third restart should be allowed after 15 seconds');
  api.androidLspRecoveryRecordStart('python', t + 26001);
  api.androidLspRecoveryRecordCrash('python', 'sessionD', t + 26002);
  const capped = api.androidLspRecoveryGate('python', t + 27000);
  ok(!capped.allowed && capped.reason === 'limit', 'Fourth restart must be blocked after three attempts in the window');
  ok(capped.retryAfterMs > 0, 'Restart cap must expose a bounded cooldown');
  ok(api.androidLspRecoveryGate('python', t + 601001).allowed, 'Expired attempts must leave the rolling 10-minute window');
  const previousFailure = api.androidLspRecoveryState('python').lastFailureAt;
  api.androidLspRecoveryRecordCrash('python', 'sessionD', t + 700000);
  ok(api.androidLspRecoveryState('python').lastFailureAt === previousFailure, 'The same crashed session must not be counted twice');
  api.androidLspRecoveryMarkStable('python');
  ok(!api.androidLspRecoveryState('python'), 'A server stable for 60 seconds must clear its crash budget');

  // Unexpected native exit is recorded and its per-session document/init caches are cleared.
  context.bcall = async route => route === '/lsp/read'
    ? { running: false, messages: [] }
    : route === '/lsp/status'
      ? { available: true, running: false, stopRequested: false }
      : {};
  api.androidLspStartPump({ id: 'session001', language: 'javascript' });
  await settle();
  ok(api.androidLspCrashRecovery.has('javascript'), 'Unexpected native exit should be recorded');
  ok(!context.androidLspOpenDocs.has('session001|src/a.js'), 'Dead-session open-document cache must be removed');
  ok(!context.androidLspDocumentVersions.has('session001|src/a.js') && !context.androidLspDocumentSnapshots.has('session001|src/a.js'), 'Dead-session document snapshots and versions must be removed');

  // Intentional stop must clean session caches without consuming recovery budget.
  api.androidLspCrashRecovery.clear();
  context.androidLspOpenDocs.add('session002|src/b.py');
  context.androidLspDocumentVersions.set('session002|src/b.py', 1);
  context.androidLspDocumentSnapshots.set('session002|src/b.py', 'x');
  context.bcall = async route => route === '/lsp/read'
    ? { running: false, messages: [] }
    : route === '/lsp/status'
      ? { available: true, running: false, stopRequested: true }
      : {};
  api.androidLspStartPump({ id: 'session002', language: 'python' });
  await settle();
  ok(!api.androidLspCrashRecovery.has('python'), 'Intentional stop must not consume recovery budget');
  ok(!context.androidLspOpenDocs.has('session002|src/b.py'), 'Intentional stop must also clean dead-session caches');

  // A failed bridge read while the native child is still alive is not a crash.
  api.androidLspCrashRecovery.clear();
  context.androidLspOpenDocs.add('session003|src/c.rs');
  let reads = 0;
  context.bcall = async route => {
    if (route === '/lsp/read') { reads++; throw new Error('synthetic bridge read failure'); }
    if (route === '/lsp/status') return { available: true, running: true, stopRequested: false };
    return {};
  };
  api.androidLspStartPump({ id: 'session003', language: 'rust' });
  await settle();
  ok(reads === 3, 'Pump should stop after its existing three bridge-read failures');
  ok(!api.androidLspCrashRecovery.has('rust'), 'Bridge read failures must not be treated as process crashes');
  ok(context.androidLspOpenDocs.has('session003|src/c.rs'), 'Live-session caches must remain when only the bridge read failed');

  // A delayed completion from an older crashed process must not overwrite the state
  // for a newer live process of the same language.
  context.androidLspOpenDocs.add('session004|src/d.go');
  context.bcall = async route => route === '/lsp/read'
    ? { running: false, messages: [] }
    : route === '/lsp/status'
      ? { available: true, running: false, stopRequested: false }
      : route === '/lsp/list'
        ? { servers: [{ id: 'session005', language: 'go', running: false, stopRequested: true, startedAt: 200 }] }
        : {};
  api.androidLspStartPump({ id: 'session004', language: 'go', startedAt: 100 });
  await settle();
  ok(!api.androidLspCrashRecovery.has('go'), 'Late exit from an older server must not poison a newer intentionally stopped session');
  ok(!context.androidLspOpenDocs.has('session004|src/d.go'), 'Removed old session caches must still be cleaned');

  const kt = read('app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt');
  ok(/val stopRequested: AtomicBoolean = AtomicBoolean\(false\)/.test(kt), 'Native session must track intentional stop');
  ok(/s\.stopRequested\.set\(true\)/.test(kt), 'Native stop must mark intentional shutdown before process destruction');
  ok(/\.put\("stopRequested", s\.stopRequested\.get\(\)\)/.test(kt), 'Native status must expose stop intent to the UI');
  ok(/status\.stopRequested!==true/.test(ui), 'UI recovery must ignore intentional stops');
  ok(/latestSession=rows\.filter\(x=>x\.language===normalized\)/.test(ui), 'Ensure-session path must close the pump/status race using native history');

  const gradle = read('app/build.gradle');
  ok(/versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle), 'Android version metadata must advance to v51.25');
  console.log(`Android LSP crash recovery verifier: ${checks}/${checks} checks passed`);
}
main().catch(error => { console.error(error); process.exitCode = 1; });
