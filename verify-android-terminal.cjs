'use strict';
const fs = require('node:fs');
const path = require('node:path');
const src = fs.readFileSync(path.join(__dirname, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const checks = [
  ['Android /run endpoint is wired', /"\/run"\s*->\s*localTerminalRun\(body\)/.test(src)],
  ['terminal read endpoint is wired', /"\/term\/read"\s*->\s*localTerminalRead\(body\)/.test(src)],
  ['terminal stop and close endpoints are wired', /\"\/term\/stop\", \"\/term\/close\"[\s\S]{0,80}localTerminalStop/.test(src)],
  ['terminal list endpoint is wired', /"\/term\/list"\s*->\s*localTerminalList\(\)/.test(src)],
  ['commands use the validated Android shell executable without root', /ProcessBuilder\(launchArgs\)/.test(src) && /linker64/.test(src) && /androidShellExecutable\(shell\)/.test(src)],
  ['each command requires native user approval', /localTerminalRun[\s\S]{0,5200}requestLocalApproval\("Run Android shell command"/.test(src)],
  ['SAF shell cwd uses the validated private execution mirror', /prepareExecutionWorkspace\(\)/.test(src) && /Path escapes active workspace/.test(src)],
  ['working directory is jailed to workspace root', /val cwd = safeFile\(cwdRaw\)\.canonicalFile/.test(src)],
  ['shell selector accepts default sh and an optional validated Bash executable', /androidShellExecutable\(shell\)/.test(src) && /androidBashExecutable\(\)/.test(src) && /AndroidBashRuntime\.ensureInstalled/.test(src)],
  ['command length is bounded', /command\.length <= 1000/.test(src)],
  ['foreground timeout is capped at 600 seconds', /coerceIn\(1, 600\)/.test(src)],
  ['background process count is capped', /count \{ !it\.exited \} < 8/.test(src)],
  ['terminal logs have bounded memory', /session\.output\.length > 200_000/.test(src) && /target\.length > 120_000/.test(src)],
  ['SAF sync-out is dirty-gated and throttled instead of running on every terminal list poll', /safExecutionSyncNeeded = AtomicBoolean\(false\)/.test(src) && /safExecutionSyncInFlight\.compareAndSet\(false, true\)/.test(src) && /now - safExecutionSyncLastAttemptMs < 30_000L/.test(src) && /syncExecutionWorkspaceWhenIdle\(nativeDone, nodeDone\)/.test(src)],
  ['terminal read supports incremental offsets', /put\("next", absoluteNext\)/.test(src) && /put\("baseOffset", session\.baseOffset\)/.test(src)],
  ['terminal stop terminates the process or PTY process group', /localTerminalStop[\s\S]{0,900}NativePty\.stop/.test(src) && /process\.destroy\(\)/.test(src)],
  ['app shutdown stops native child processes', /override fun onDestroy\(\)[\s\S]{0,2200}nativeTerminals\.values\.forEach/.test(src)],
  ['runtime metadata advertises PTY only after the real NativePty ABI probe passes', /put\(\"ptyAvailable\", nativePtyAvailable\(\)\)/.test(src) && /private fun nativePtyStatus\(\)/.test(src)],
  ['unsupported shell options and missing Bash fail explicitly', /Android Local supports \/system\/bin\/sh/.test(src) && /Bundled Android Bash is unavailable/.test(src)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android terminal source checks passed`);
process.exitCode = failed ? 1 : 0;
