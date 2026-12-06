'use strict';
/* Phase 13 regression suite. Source-level audits are explicitly static; real device
   behavior is not claimed. The Phase 12 suite is executed as a real child process. */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { execFileSync, spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const upstream = path.resolve(root, '..', 'antigem-upstream');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const kt = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const ptyKt = read('app/src/main/java/com/codespace/android/NativePty.kt');
const ptyCpp = read('app/src/main/cpp/native-pty.cpp');
const terminalJs = read('codespace-core-3.18.4/src-js/17-terminal.js');
const composerJs = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const phase12Js = read('codespace-core-3.18.4/src-js/30-antigem-phase12-engine.js');
const gradle = read('app/build.gradle');
const matrix = read('ANTIGEM-PHASE13-CAPABILITY-PARITY-MATRIX.md');
const checklist = read('ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md');

function cleanEnv() {
  const env = { ...process.env };
  delete env.NODE_TEST_CONTEXT;
  delete env.NODE_TEST_REPORTER;
  return env;
}

test('phase13: recorded upstream pin and packaged bridge binary are unchanged', () => {
  const pin = '3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed';
  assert.ok([matrix, checklist, read('ANTIGEM-OPENCODE-INTEGRATION-STATUS.md')].some(x => x.includes(pin)), 'pinned upstream provenance must be recorded');
  if (fs.existsSync(path.join(upstream, '.git'))) {
    const head = execFileSync('git', ['-c', 'safe.directory=*', '-C', upstream, 'rev-parse', 'HEAD'], { encoding: 'utf8' }).trim();
    assert.equal(head, pin);
  }
  const bin = path.join(root, 'app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so');
  const hash = crypto.createHash('sha256').update(fs.readFileSync(bin)).digest('hex');
  assert.equal(hash, '1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014');
});

test('phase13: terminal routes extend existing APIs without a second server', () => {
  for (const route of ['/term/signal', '/term/cancel', '/term/kill', '/term/info', '/term/start', '/term/read', '/term/write', '/term/resize', '/term/stop', '/term/list']) {
    assert.ok(kt.includes('"' + route + '"'), 'missing route ' + route);
  }
  assert.match(kt, /private fun localTerminalSignal\(body: JSONObject\)/);
  assert.match(kt, /private fun localTerminalInfo\(body: JSONObject\)/);
  // The new behavior must not introduce a duplicate terminal engine or listener.
  assert.equal((ptyKt.match(/object NativePty/g) || []).length, 1);
  assert.equal((kt.match(/data class NativeTerminalSession/g) || []).length, 1);
  assert.equal((read('app/src/main/cpp/native-pty.cpp').match(/Java_com_codespace_android_NativePty_start/g) || []).length, 1);
  assert.doesNotMatch(ptyKt, /ServerSocket|HttpServer/);
});

test('phase13: signal schema matches upstream terminal_kill_process', () => {
  for (const name of ['SIGINT', 'SIGTERM', 'SIGKILL', 'CTRL+C']) {
    assert.ok(ptyCpp.includes('"' + name + '"'), 'missing signal mapping ' + name);
    assert.ok(kt.includes('"' + name + '"'), 'missing Kotlin signal acceptance ' + name);
  }
  assert.match(ptyCpp, /Java_com_codespace_android_NativePty_signal/);
  assert.match(ptyCpp, /kill\(-static_cast<pid_t>\(pid\), number\)/);
  assert.match(kt, /requestLocalApproval\("Signal Android terminal process"/);
  assert.match(terminalJs, /bcall\('\/term\/signal', \{ session_id: id, signal \}\)/);
});

test('phase13: environment handling is explicit and protects secrets', () => {
  assert.match(ptyKt, /external fun startWithEnv/);
  assert.match(ptyKt, /startWithEnv\(cwd, home, tmp, shell, cols, rows, ""\)/);
  assert.doesNotMatch(ptyCpp, /extern char\*\* environ/);
  assert.doesNotMatch(ptyCpp, /for \(char\*\* current = environ/);
  // Native PTY uses a bounded POSIX envp buffer, not STL, so the JNI library can link with -nostdlib++.
  assert.match(ptyCpp, /char\*\* envp = static_cast<char\*\*>\(calloc\(/);
  assert.match(ptyCpp, /extra_count = env_count/);
  assert.match(ptyCpp, /make_env_entry\(\"TERM\", \"xterm-256color\"\)/);
  assert.match(ptyCpp, /make_env_entry\(\"COLORTERM\", \"truecolor\"\)/);
  assert.match(kt, /Sensitive environment variables are not allowed/);
  assert.match(kt, /Regex\("\(KEY\|TOKEN\|SECRET\|PASSWORD\|CREDENTIAL\|AUTH\|PASS\|PRIVATE\|COOKIE\)"/);
  assert.match(kt, /envEntries\.filterNot \{ it\.first in setOf\("PATH", "CODESPACE_TOOLS_HOME", "CODESPACE_TOOLS_BIN"\) \}\.forEach \{ environment\(\)\[it\.first\] = it\.second \}/);
  assert.match(kt, /NativePty\.startWithEnv/);
});

test('phase13: upstream-compatible session metadata is exposed', () => {
  for (const field of ['session_id', 'working_directory', 'last_command', 'is_running', 'started_at_ms', 'exit_code', 'output', 'cols', 'rows', 'env']) {
    assert.ok(kt.includes('"' + field + '"'), 'missing metadata field ' + field);
  }
  assert.match(kt, /\.put\("exitCode", s\.exitCode \?: JSONObject\.NULL\)/);
  assert.match(kt, /\.put\("isCommandRunning", !s\.exited\)/);
});

test('phase13: real PTY lifecycle, cwd jail and 8-session cap are preserved', () => {
  assert.match(ptyCpp, /forkpty\(&master/);
  assert.match(ptyCpp, /PR_SET_PDEATHSIG/);
  assert.match(ptyCpp, /WIFSIGNALED\(status\)\) return 128 \+ WTERMSIG\(status\)/);
  assert.match(kt, /Path escapes (?:Local|active) workspace/);
  assert.match(kt, /at most 8 active terminal processes/);
  assert.match(kt, /SAF folders cannot be cwd/);
  assert.match(kt, /NativePty\.stop\(session\.ptyFd, session\.ptyPid\)/);
  assert.match(kt, /waitForExit\(session\.ptyPid, 2000\)/);
});

test('phase13: resize, ANSI handling and output streaming are preserved', () => {
  assert.match(ptyCpp, /TIOCSWINSZ/);
  assert.match(terminalJs, /term\.onResize/);
  assert.match(terminalJs, /\/term\/resize/);
  assert.match(terminalJs, /connectTermStream|termPoll/);
  assert.match(terminalJs, /stripAnsi/);
  assert.match(ptyCpp, /make_env_entry\(\"TERM\", \"xterm-256color\"\)/);
  assert.match(ptyCpp, /make_env_entry\(\"COLORTERM\", \"truecolor\"\)/);
});

test('terminal UI is streamlined without adding voice features or hidden approval', () => {
  assert.doesNotMatch(terminalJs, /microphone|speech|SpeechRecognition|getUserMedia|MediaRecorder/i);
  assert.doesNotMatch(composerJs, /microphone|speech|getUserMedia/i);
  assert.doesNotMatch(kt, /requestLocalApproval\([^\n]*auto/i);
  assert.doesNotMatch(ptyKt, /approve|auto/i);
  // Termux-style direct terminal input replaces the separate command composer;
  // the existing kill control remains single and its endpoint is unchanged.
  assert.ok(terminalJs.includes("$('termCmd')"));
  assert.match(terminalJs, /termCmdField\.addEventListener\('keydown'/);
  assert.equal((terminalJs.match(/\$\('termKill'\)\.onclick/g) || []).length, 1);
  assert.equal((terminalJs.match(/className = 'ttab'/g) || []).length, 1);
});

test('phase13: CLI compatibility and Phase 12 engine remain intact', () => {
  assert.match(phase12Js, /window\.phase12DetectIntent = detectIntent/);
  assert.match(phase12Js, /window\.runPhase12AutoRepair = runPhase12AutoRepair/);
  assert.match(composerJs, /runOpenCodeAndroidLocal/);
  assert.match(phase12Js, /engine !== 'antigem-opencode-bridge'/);
  assert.match(kt, /"\/opencode\/run"/);
  assert.match(kt, /"\/phase12\/snapshot\/save"/);
});

test('phase13: GPL archive includes every modified integration source and report', () => {
  assert.match(gradle, /CodeSpace-AntiGem-Phase(?:13|14|15|16|17|18|19|20|21|22|23|24|25)-GPL-source\.zip/);
  for (const name of ['NativePty.kt', 'native-pty.cpp', '17-terminal.js', 'MainActivity.kt', '30-antigem-phase12-engine.js']) {
    assert.ok(gradle.includes(name), 'GPL archive missing ' + name);
  }
  for (const name of ['CAPABILITY-PARITY-MATRIX', 'IMPLEMENTATION-REPORT', 'TEST-REPORT', 'DEVICE-TEST-CHECKLIST']) {
    assert.ok(gradle.includes('ANTIGEM-PHASE13-' + name + '.md'), 'GPL archive missing report ' + name);
  }
});

test('phase13: audit and device checklist explicitly separate verified from pending', () => {
  assert.match(matrix, /Fully implemented/);
  assert.match(matrix, /Partially implemented/);
  assert.match(matrix, /Implemented upstream \/ Missing in CodeSpace/);
  assert.match(matrix, /Not applicable on Android/);
  assert.match(checklist, /PENDING/);
  assert.match(checklist, /no physical ARM64 Android device/);
});

test('phase13: Phase 12 regression suite passes as a real child process', () => {
  const target = path.join(root, 'codespace-core-3.18.4/tests/antigem-phase12-autonomous-repair.test.js');
  const r = spawnSync(process.execPath, ['--test', target], { cwd: root, env: cleanEnv(), encoding: 'utf8', timeout: 300000 });
  assert.equal(r.status, 0, r.stdout + '\n' + r.stderr);
  assert.match(r.stdout + r.stderr, /[#ℹ] tests 11/);
  assert.match(r.stdout + r.stderr, /[#ℹ] pass 11/);
  assert.match(r.stdout + r.stderr, /[#ℹ] fail 0/);
});
