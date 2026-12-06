'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '..', '..');
const source = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/17-terminal.js'), 'utf8');
const desktop = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/js/app.js'), 'utf8');
const android = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/app.js'), 'utf8');
const androidModule = fs.readFileSync(path.join(root, 'app/src/main/assets/codespace-web/js/17-terminal.js'), 'utf8');

test('terminal errors do not automatically send debug/repair prompts to the agent', () => {
  for (const bundle of [source, desktop, android, androidModule]) {
    assert.doesNotMatch(bundle, /AUTOMATIC DEBUG \/ REPAIR \+ VERIFICATION LOOP/);
    assert.doesNotMatch(bundle, /autoDiagnoseAndRepair\s*\(/);
  }
  assert.match(source, /const WF_REFRESH_IDLE_MS = 30000/);
  assert.match(source, /const WF_REFRESH_ACTIVE_MS = 20000/);
  assert.match(source, /scheduleWorkflowRefresh\(WF_HAS_RUNNING_SESSIONS \? WF_REFRESH_ACTIVE_MS : WF_REFRESH_IDLE_MS\)/);
  assert.doesNotMatch(source, /autoDiagnoseAndRepair\s*\(/);
});
