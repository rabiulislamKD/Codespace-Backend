'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const root = __dirname;
const modulePath = path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const source = fs.readFileSync(modulePath, 'utf8');
const start = source.indexOf('const ANDROID_LSP_RESTART_WINDOW_MS=');
const end = source.indexOf('\nasync function androidLspSync(', start);
if (start < 0 || end < 0) throw new Error('Could not locate LSP session ensure function');
const functionSource = source.slice(start, end) + '\nandroidLspStartPump=()=>{pumps++;};globalThis.ensureSessionUnderTest=androidLspEnsureSession;globalThis.ensureFlightsUnderTest=androidLspEnsureFlights;';
function assert(value, message) { if (!value) throw new Error(message); }
async function run() {
  let autostarts = 0, initializes = 0, initialized = 0, stops = 0, pumps = 0, now = 1_000_000;
  const context = {
    androidLspEnsureFlights: new Map(), androidLspInit: new Map(), Date: { now: () => now }, $: () => ({ textContent: '' }),
    bcall: async (route, body) => {
      if (route === '/lsp/list') return { servers: [] };
      if (route === '/lsp/autostart') { autostarts++; await new Promise(r => setTimeout(r, 20)); return { available: true, id: 'lsp_session_00000001', language: body.language, running: true }; }
      if (route === '/lsp/initialize') { initializes++; return { requestId: 'init-1' }; }
      if (route === '/lsp/initialized') { initialized++; return { sent: true }; }
      if (route === '/lsp/stop') { stops++; return { stopped: true }; }
      throw new Error('Unexpected route: ' + route);
    },
    androidLspWaitResponse: async () => ({ result: {} }),
    pumps: 0,
  };
  vm.runInNewContext(functionSource, context);
  const [a, b, c] = await Promise.all([
    context.ensureSessionUnderTest('javascript'),
    context.ensureSessionUnderTest(' javascript '),
    context.ensureSessionUnderTest('JAVASCRIPT'),
  ]);
  assert(a.id === b.id && b.id === c.id, 'Concurrent callers did not receive the same session');
  assert(autostarts === 1, 'Concurrent callers started more than one process');
  assert(initializes === 1 && initialized === 1, 'Concurrent callers initialized the process more than once');
  assert(context.pumps === 1, 'Concurrent callers started more than one message pump');
  assert(context.ensureFlightsUnderTest.size === 0, 'Single-flight entry was not cleaned after success');

  // A failed initialization must clean its flight and stop the failed process so a later
  // editor action can make one fresh attempt rather than inheriting a rejected promise.
  let attempt = 0;
  context.bcall = async (route, body) => {
    if (route === '/lsp/list') return { servers: [] };
    if (route === '/lsp/autostart') { attempt++; return { available: true, id: `lsp_retry_${String(attempt).padStart(8, '0')}`, language: body.language, running: true }; }
    if (route === '/lsp/initialize') return { requestId: `init-${attempt}` };
    if (route === '/lsp/initialized') return { sent: true };
    if (route === '/lsp/stop') { stops++; return { stopped: true }; }
    throw new Error('Unexpected retry route: ' + route);
  };
  context.androidLspWaitResponse = async () => attempt === 1 ? { error: { message: 'synthetic init failure' } } : { result: {} };
  let failed = false;
  try { await context.ensureSessionUnderTest('python'); } catch { failed = true; }
  assert(failed && context.ensureFlightsUnderTest.size === 0, 'Failed initialization left a stale flight');
  const tooSoon = await context.ensureSessionUnderTest('python');
  assert(tooSoon === null && attempt === 1, 'Initialization failure must enforce the first restart cooldown');
  now += 1000;
  const recovered = await context.ensureSessionUnderTest('python');
  assert(recovered.id === 'lsp_retry_00000002', 'Retry did not create a fresh session');
  assert(stops === 1, 'Failed session was not stopped exactly once');
  assert(attempt === 2, 'Retry did not perform exactly one new autostart');

  // A process in the native graceful-shutdown handshake must not be reused or
  // replaced concurrently while its process slot is still occupied.
  context.bcall = async (route) => route === '/lsp/list'
    ? { servers: [{ id: 'lsp_closing_0000001', language: 'rust', running: true, processAlive: true, stopping: true, stopRequested: true, startedAt: 900 }] }
    : (() => { throw new Error('Unexpected route while server is stopping: ' + route); })();
  const closing = await context.ensureSessionUnderTest('rust');
  assert(closing === null, 'Ensure-session must wait rather than race a stopping process');
  assert(context.ensureFlightsUnderTest.size === 0, 'Stopping-session guard must release its single-flight entry');

  // Completed stops remain in native history with stopping=true. They must not
  // permanently suppress a later user-requested start for that language.
  let resumedStarts = 0;
  context.bcall = async (route, body) => {
    if (route === '/lsp/list') return { servers: [{ id: 'lsp_closed_00000001', language: 'rust', running: false, processAlive: false, stopping: true, stopRequested: true, startedAt: 900 }] };
    if (route === '/lsp/autostart') { resumedStarts++; return { available: true, id: 'lsp_resumed_00000001', language: body.language, running: true }; }
    if (route === '/lsp/initialize') return { requestId: 'resume-init' };
    if (route === '/lsp/initialized') return { sent: true };
    throw new Error('Unexpected route during post-stop restart: ' + route);
  };
  const resumed = await context.ensureSessionUnderTest('rust');
  assert(resumed && resumed.id === 'lsp_resumed_00000001', 'A completed intentional stop must allow a fresh session');
  assert(resumedStarts === 1, 'A completed stop must trigger exactly one new start');
  console.log('LSP lifecycle recovery: 12/12 assertions passed');
}
run().catch(error => { console.error(error); process.exitCode = 1; });
