'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..', '..');
const terminal = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/17-terminal.js'), 'utf8');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');

test('terminal output is coalesced into animation-frame batches', () => {
  assert.match(terminal, /function queueTermOutput\(id, data\)/);
  assert.match(terminal, /requestAnimationFrame\(\(\) => \{/);
  assert.match(terminal, /T\.outputPending\.clear\(\)/);
  assert.match(terminal, /queueTermOutput\(id, r\.data\)/);
  assert.match(terminal, /queueTermOutput\(id, ev\.data\)/);
});

test('Android terminal polling is single-flight and local-only', () => {
  assert.match(terminal, /if \(document\.hidden \|\| T\.pollBusy \|\|/);
  assert.match(terminal, /T\.pollBusy = true/);
  assert.match(terminal, /pollGeneration/);
  assert.match(terminal, /finally \{\s*if \(T\.pollAbort === controller\) T\.pollAbort = null;\s*if \(generation === T\.pollGeneration\) T\.pollBusy = false;/);
  assert.match(terminal, /L\.bridgeUrl !== 'codespace-native:\/\/local'/);
  assert.match(terminal, /setTimeout\(async \(\) => \{ T\.timer = null; await termPoll\(\); scheduleTermPoll\(T\.pollDelay \|\| 600\); \}/);
});

test('terminal list and workflow status refreshes are decoupled and less frequent', () => {
  const refresh = terminal.slice(terminal.indexOf('async function refreshTerms()'), terminal.indexOf('async function termPoll()'));
  assert.doesNotMatch(refresh, /refreshWorkflow\(/);
  assert.match(terminal, /setInterval\(refreshTerms, 8000\)/);
  assert.match(terminal, /const WF_REFRESH_IDLE_MS = 30000/);
  assert.match(terminal, /const WF_REFRESH_ACTIVE_MS = 20000/);
  assert.match(terminal, /WF_HAS_RUNNING_SESSIONS \? WF_REFRESH_ACTIVE_MS : WF_REFRESH_IDLE_MS/);
  assert.match(terminal, /WF_LAST_RENDER_SIGNATURE/);
  assert.doesNotMatch(terminal, /setInterval\(\(\) => \{ if \(!document\.hidden && B\.ok\) refreshWorkflow\(\); \}, 15000\)/);
});

test('SAF terminal sync-out runs only for dirty workspaces, with in-flight and retry guards', () => {
  assert.match(activity, /private val safExecutionSyncNeeded = AtomicBoolean\(false\)/);
  assert.match(activity, /private val safExecutionSyncInFlight = AtomicBoolean\(false\)/);
  assert.match(activity, /private fun markSafExecutionDirty\(\)/);
  assert.match(activity, /now - safExecutionSyncLastAttemptMs < 30_000L/);
  assert.match(activity, /safExecutionSyncInFlight\.compareAndSet\(false, true\)/);
  const listing = activity.slice(activity.indexOf('private fun localTerminalList()'), activity.indexOf('private fun localSandboxCapabilities()'));
  assert.match(listing, /syncExecutionWorkspaceWhenIdle\(nativeDone, nodeDone\)/);
  assert.doesNotMatch(listing, /finishExecutionWorkspace\(\)/);
});


test('terminal printable keystrokes are coalesced before bridge writes', () => {
  assert.match(terminal, /function scheduleTermInputFlush\(id, state\)/);
  assert.match(terminal, /state\.buffer \+= data/);
  assert.match(terminal, /setTimeout\(\(\) => \{ state\.timer = null; flushTermInput\(id\); \}, 12\)/);
  assert.match(terminal, /const urgent = \/\[\\r\\n\\t\\x1b/);
});

test('terminal idle polling backs off and active output restores a fast cadence', () => {
  assert.match(terminal, /T\.pollDelay = 350/);
  assert.match(terminal, /Math\.min\(1600, Math\.max\(500/);
  assert.match(terminal, /Math\.min\(2400, Math\.max\(700/);
  assert.match(terminal, /scheduleTermPoll\(T\.pollDelay \|\| 600\)/);
});

test('plain terminal output updates incrementally instead of rewriting the full transcript per frame', () => {
  assert.match(terminal, /function appendTermOutput\(id, chunk\)/);
  assert.match(terminal, /T\.renderedNode\.appendData\(chunk\)/);
  assert.match(terminal, /T\.renderedNode\.deleteData\(0, excess\)/);
  assert.doesNotMatch(terminal, /if \(termId === T\.active && !xt\) drawTermOut\(\)/);
});
