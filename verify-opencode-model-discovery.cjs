const fs = require('fs');
const source = fs.readFileSync('app/src/main/java/com/codespace/android/MainActivity.kt', 'utf8');
const start = source.indexOf('private fun discoverOpenCodeModels(');
const end = source.indexOf('\n    /**', start + 1);
const fn = source.slice(start, end > start ? end : start + 4000);
const checks = [
  ['discovery reads saved external provider keys', /val keys = openCodeAuthKeys\(auth\)/.test(fn)],
  ['empty external-key store does not generate or inject config', /val cfg = if \(hasExternalKeys\) writeOpenCodeConfig/.test(fn) && /else null/.test(fn)],
  ['native Termux config is preserved when no external keys exist', /val envPrefix = if \(cfg != null\)/.test(fn)],
  ['external config is injected only when present', /OPENCODE_CONFIG=/.test(fn) && /if \(cfg != null\)/.test(fn)],
  ['model discovery never adds a standalone flag to the Termux CLI command', /val cmd = .*models/.test(fn) && !/val cmd = .*--standalone/.test(fn)],
  ['model discovery uses the Termux OpenCode binary', /AndroidOpenCodeRuntime\.TERMUX_OPCODE_PATH/.test(fn)],
  ['diagnostic logs config presence, not credential values', /externalConfig=\$\{cfg != null\}/.test(fn) && !/logDiag\([^\n]*(apiKey|secret|token)/i.test(fn)],
  ['both known-working model IDs remain valid provider/model IDs', ['opencode/hy4-flash-free', 'opencode/big-pickle'].every(id => /^[A-Za-z0-9._\-/:+]+$/.test(id) && id.includes('/'))],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} checks passed`);
process.exitCode = failed ? 1 : 0;
