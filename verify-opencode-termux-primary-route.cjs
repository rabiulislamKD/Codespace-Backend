'use strict';
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const assert = require('node:assert/strict');

(async () => {
  const root = __dirname;
  const sourceFile = path.join(root, 'codespace-core-3.18.4/src-js/19-activitybar-composer.js');
  const assetFile = path.join(root, 'app/src/main/assets/codespace-web/js/19-activitybar-composer.js');
  const bundleFile = path.join(root, 'app/src/main/assets/codespace-web/js/app.js');
  const source = fs.readFileSync(sourceFile, 'utf8');
  const asset = fs.readFileSync(assetFile, 'utf8');
  const bundle = fs.readFileSync(bundleFile, 'utf8');
  assert.equal(asset, source, 'Android asset module must match canonical source');

  const start = source.indexOf('async function runOpenCodeAndroidLocal(text, sess) {');
  const end = source.indexOf('\nasync function runOpenCodeChat(', start);
  assert.ok(start >= 0 && end > start, 'Android local chat runner must exist');
  const fn = source.slice(start, end);
  assert.match(fn, /runOpenCodeAndroidLocalOnce\(text, sess\)/, 'chat must call the Termux CLI runner');
  assert.doesNotMatch(fn, /runOpenCodeAntiGemNative|runPhase12AutoRepair|phase12DetectIntent/,
    'ordinary chat must not be intercepted by the separate server bridge');
  assert.match(fn, /termux-opencode-run-direct/, 'route must be recorded in diagnostics');
  assert.ok(bundle.includes('termux-opencode-run-direct'), 'built Android bundle must include direct CLI routing');

  const metrics = { direct: 0, bridge: 0, phase12: 0 };
  const expected = { exitCode: 0, state: 'COMPLETED', text: 'OK', sessionId: 'ses_cli_1234' };
  const context = {
    ocRunActive: false,
    runOpenCodeAndroidLocalOnce: async () => { metrics.direct++; return expected; },
    ocExecLog: () => {},
    addErr: () => {},
    looksLikeQuotaFailure: () => false,
    isAccountWideQuotaFailure: () => false,
    ctrl: null,
    window: {
      runOpenCodeAntiGemNative: async () => { metrics.bridge++; throw new Error('bridge should not be called'); },
      phase12DetectIntent: () => { metrics.phase12++; return true; },
      runPhase12AutoRepair: async () => { metrics.phase12++; throw new Error('phase12 should not be called'); }
    },
    Promise, String, Number, Date, Math, JSON, setTimeout, clearTimeout, console
  };
  vm.createContext(context);
  vm.runInContext('let ocRunActive = false;\n' + fn + '\nthis.__run = runOpenCodeAndroidLocal;', context);
  const result = await context.__run('Reply with exactly OK', { title: 'CLI test' });
  assert.equal(result, expected);
  assert.deepEqual(metrics, { direct: 1, bridge: 0, phase12: 0 });
  console.log('PASS Android regular chat calls the Termux CLI runner directly');
  console.log('PASS regular chat does not start or call the AntiGem opencode serve bridge');
  console.log('PASS regular chat does not auto-intercept through Phase 12');
  console.log('PASS Android bundle includes the direct CLI route');
  console.log('4/4 Termux primary-route regression checks passed');
})().catch(error => {
  console.error(error && error.stack || error);
  process.exitCode = 1;
});
