const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const core = path.join(__dirname, '..');
const root = path.join(core, '..');
const read = p => fs.readFileSync(p, 'utf8');
const meters = read(path.join(core, 'src-js/07-meters-approvals.js'));
const composer = read(path.join(core, 'src-js/19-activitybar-composer.js'));
const androidBundle = read(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'));
const androidHtml = read(path.join(root, 'app/src/main/assets/codespace-web/index.html'));
const androidCss = read(path.join(root, 'app/src/main/assets/codespace-web/css/07-extras.css')) +
  read(path.join(root, 'app/src/main/assets/codespace-web/css/08-layout.css'));
const activity = read(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'));
const config = JSON.parse(read(path.join(root, 'app/google-services.json')));

function getFlushFunction(source) {
  const start = source.indexOf('async function csFlushQueuedMessages()');
  const end = source.indexOf('\nfunction setBusy(', start);
  assert.ok(start >= 0 && end > start, 'could not locate queue flush function');
  return source.slice(start, end).trim();
}

test('unapproved queued message is never dispatched by AI completion flush', async () => {
  const sent = [];
  const sandbox = {
    CS_QUEUED_MESSAGES: [{ text: 'hold this prompt', approved: false, files: [], textFiles: [], images: [], elements: [], selection: '' }],
    csQueueFlushing: false,
    ctrl: null,
    sendPreparing: false,
    ocRunActive: false,
    curId: 'session-1',
    sessions: [],
    csQueuedSnapshotHasContent: item => !!String(item.text || '').trim(),
    csRenderQueueHint() {},
    send: async item => sent.push(item.text),
    saveSessionsLocal() {}, renderHistory() {}, renderSessions() {}, updateMeters() {}, addErr() {}
  };
  vm.runInNewContext(getFlushFunction(meters) + '\nthis.runFlush = csFlushQueuedMessages;', sandbox);
  await sandbox.runFlush();
  assert.deepEqual(sent, []);
  assert.equal(sandbox.CS_QUEUED_MESSAGES.length, 1);
});

test('explicit approval dispatches queued message only after the active run is idle', async () => {
  const sent = [];
  const sandbox = {
    CS_QUEUED_MESSAGES: [{ text: 'send after approval', approved: true, files: [], textFiles: [], images: [], elements: [], selection: '' }],
    csQueueFlushing: false,
    ctrl: null,
    sendPreparing: false,
    ocRunActive: false,
    curId: 'session-1',
    sessions: [],
    csQueuedSnapshotHasContent: item => !!String(item.text || '').trim(),
    csRenderQueueHint() {},
    send: async item => sent.push(item.text),
    saveSessionsLocal() {}, renderHistory() {}, renderSessions() {}, updateMeters() {}, addErr() {}
  };
  vm.runInNewContext(getFlushFunction(meters) + '\nthis.runFlush = csFlushQueuedMessages;', sandbox);
  await sandbox.runFlush();
  assert.deepEqual(sent, ['send after approval']);
  assert.equal(sandbox.CS_QUEUED_MESSAGES.length, 0);
});

test('Stop clears the queue and busy completion cannot flush unapproved messages', () => {
  assert.match(meters, /function csStopActiveRun\(\)\s*\{\s*CS_QUEUED_MESSAGES\.length = 0;/);
  assert.match(meters, /if \(!b\)\s*\{[\s\S]*?if \(CS_QUEUED_MESSAGES\.some\(item => item\.approved && csQueuedSnapshotHasContent\(item\)\)\) csFlushQueuedMessages\(\);/);
  assert.match(meters, /latest\.approved = false/);
  assert.match(composer, /\$\('csQueuedSendNow'\)\?\.addEventListener\('click', \(\) => csSendQueuedNow\(\)\)/);
  assert.match(composer, /\$\('csQueuedInput'\)\?\.addEventListener\('input', e => csUpdateQueuedDraft\(e\.target\.value\)\)/);
});

test('Android runtime bundle contains the explicit queue guard and preserves Android tab context bridge', () => {
  assert.match(androidBundle, /item\.approved && csQueuedSnapshotHasContent\(item\)/);
  assert.match(androidBundle, /\$\('csQueuedSendNow'\)\?\.addEventListener\('click'/);
  assert.match(androidBundle, /function wsBuildTabContext\(/);
  assert.match(androidBundle, /function wsImportTabContext\(/);
  assert.match(androidBundle, /import\('\.\/uwb-connector\.js'\)/);
});

test('extra-message composer is full width, separate from the main input, and has a real Send Now control', () => {
  assert.match(androidHtml, /id="csQueuedBanner"[\s\S]*?id="csQueuedInput"[\s\S]*?id="csQueuedSendNow"/);
  assert.match(androidCss, /\.cs-queued-banner textarea\{[^}]*width:100%/);
  assert.match(androidCss, /#composer\s+\.cbox\s*>\s*\.cs-queued-banner\s*\{\s*grid-column:(?:1\/-1|1)!important;grid-row:1!important/);
  assert.match(androidCss, /#composer\s+\.cbox\s*>\s*textarea#input\s*\{\s*grid-column:1!important;grid-row:2!important/);
});

test('Google sign-in error now displays and can copy the installed APK OAuth diagnostics', () => {
  assert.match(activity, /GET_SIGNING_CERTIFICATES/);
  assert.match(activity, /GET_SIGNATURES/);
  assert.match(activity, /fingerprint\("SHA-1"\)/);
  assert.match(activity, /fingerprint\("SHA-256"\)/);
  assert.match(activity, /R\.string\.default_web_client_id/);
  assert.match(activity, /setNeutralButton\("Copy setup details"\)/);
  assert.equal(config.client[0].client_info.android_client_info.package_name, 'com.codespace.android');
  assert.ok(config.client[0].oauth_client.some(x => x.client_type === 3), 'Web OAuth client ID must exist');
});


function extractFunction(source, name) {
  const marker = (name === 'csFlushQueuedMessages' ? 'async function ' : 'function ') + name + '(';
  const start = source.indexOf(marker);
  assert.ok(start >= 0, 'missing ' + name);
  const open = source.indexOf('{', start);
  let depth = 0, quote = '', escaped = false;
  for (let i = open; i < source.length; i++) {
    const c = source[i];
    if (quote) {
      if (escaped) escaped = false;
      else if (c === '\\') escaped = true;
      else if (c === quote) quote = '';
      continue;
    }
    if (c === '"' || c === "'" || c === '`') { quote = c; continue; }
    if (c === '{') depth++;
    else if (c === '}' && --depth === 0) return source.slice(start, i + 1);
  }
  assert.fail('unclosed function ' + name);
}

test('setBusy(false) runtime path never dispatches a queued prompt without explicit approval', async () => {
  const code = [
    extractFunction(meters, 'csQueuedSnapshotHasContent'),
    extractFunction(meters, 'csSendQueuedNow'),
    extractFunction(meters, 'csFlushQueuedMessages'),
    extractFunction(meters, 'csStopActiveRun'),
    extractFunction(meters, 'setBusy')
  ].join('\n');
  const sent = [];
  const elements = {
    ctxHint: { dataset: {}, textContent: '' },
    sendBtn: { hidden: true },
    input: { disabled: true, focus() {} },
    appr: null
  };
  const sandbox = {
    CS_QUEUED_MESSAGES: [{ text: 'must wait for confirmation', approved: false, files: [], textFiles: [], images: [], elements: [], selection: '' }],
    csQueueFlushing: false, csUiBusy: true, csAiBgActive: false,
    ctrl: null, sendPreparing: false, ocRunActive: false,
    curId: 'session-1', sessions: [], navigator: { maxTouchPoints: 1 },
    window: { matchMedia: () => ({ matches: true }) },
    $: id => elements[id] || null,
    wsOnBusy() {}, csSetAiBackground() {}, csUpdateBusyHint() {}, csUpdatePrimaryButton() {},
    csRenderQueueHint() {}, updateMeters() {}, saveSessionsLocal() {}, renderHistory() {}, renderSessions() {},
    addErr() {}, send: async item => { sent.push(item.text); }
  };
  vm.createContext(sandbox);
  vm.runInContext(code, sandbox);

  sandbox.setBusy(false);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.deepEqual(sent, [], 'normal AI completion must not send an unapproved prompt');
  assert.equal(sandbox.CS_QUEUED_MESSAGES.length, 1);

  sandbox.ctrl = { abort() {} };
  sandbox.csSendQueuedNow();
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.deepEqual(sent, [], 'Send Now while a turn is active must wait for that turn to become idle');

  sandbox.ctrl = null;
  sandbox.setBusy(false);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.deepEqual(sent, ['must wait for confirmation'], 'explicitly approved prompt must dispatch after the active turn ends');
  assert.equal(sandbox.CS_QUEUED_MESSAGES.length, 0);

  sandbox.CS_QUEUED_MESSAGES.push({ text: 'discard on Stop', approved: true, files: [], textFiles: [], images: [], elements: [], selection: '' });
  sandbox.ctrl = { abort() {} };
  sandbox.csStopActiveRun();
  sandbox.ctrl = null;
  sandbox.setBusy(false);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.deepEqual(sent, ['must wait for confirmation'], 'Stop must discard even an approved-but-not-yet-dispatched prompt');
  assert.equal(sandbox.CS_QUEUED_MESSAGES.length, 0);
});
