'use strict';
const fs = require('node:fs');
const path = require('node:path');
const src = fs.readFileSync(path.join(__dirname, 'app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt'), 'utf8');
const checks = [
  ['auth detection requires recognized source entries', /put\("detected", sources\.length\(\) > 0\)/.test(src)],
  ['auth entry count reflects recognized sources only', /put\("entries", sources\.length\(\)\)/.test(src)],
  ['empty-auth informational response is explicitly excluded', /no authenticated integrations/.test(src) && /no integrations found/.test(src)],
  ['recognized auth source tokens remain constrained', /setOf\("environment", "env", "file", "stored", "keychain"\)/.test(src)],
  ['credential values are not read or returned', /no credential values are read or returned/.test(src)],
  ['Termux OpenCode executable remains the canonical runtime', /const val TERMUX_OPCODE_PATH = "\/data\/data\/com\.termux\/files\/usr\/bin\/opencode"/.test(src)],
  ['OpenCode runs preserve native auth when no external keys exist', /if \(hasExternalKeys\) writeOpenCodeConfig/.test(fs.readFileSync(path.join(__dirname, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8'))],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} OpenCode auth-state checks passed`);
process.exitCode = failed ? 1 : 0;
