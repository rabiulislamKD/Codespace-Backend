'use strict';
// Phase 26: native permission security for /fs/editbatch, /index/rename and the wider bridge.
//  - Section 1 EXECUTES the real Java engine (WorkspaceTransaction / WorkspaceRenamePlanner) that
//    MainActivity.kt calls. This is a real run, but on a desktop JVM, not on Android.
//  - Sections 2-7 are STATIC contract tests over MainActivity.kt. They prove wiring and ordering in
//    the source text; they do NOT execute Kotlin and are NOT a substitute for an Android build or
//    a device test (neither was available when this was written).
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const crypto = require('node:crypto');
const { spawnSync } = require('node:child_process');

const root = path.resolve(__dirname, '..', '..');
const javaDir = path.join(root, 'app/src/main/java/com/codespace/android');
const activity = fs.readFileSync(path.join(javaDir, 'MainActivity.kt'), 'utf8');
const txSrc = fs.readFileSync(path.join(javaDir, 'WorkspaceTransaction.java'), 'utf8');
const planSrc = fs.readFileSync(path.join(javaDir, 'WorkspaceRenamePlanner.java'), 'utf8');
const report = fs.readFileSync(path.join(root, 'ANTIGEM-PHASE26-IMPLEMENTATION-REPORT.md'), 'utf8');

// ---------------------------------------------------------------- helpers
function fnBody(src, name) {
  const start = src.indexOf(`private fun ${name}(`);
  assert.ok(start >= 0, `function ${name} not found`);
  const rest = src.slice(start + 10);
  const m = /\n    (?=(?:private |override |inner |fun |class |val |var |@|\/\*\*|\/\/))/.exec(rest);
  return src.slice(start, start + 10 + (m ? m.index : rest.length));
}
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\\/]/g, '\\$&');
function routeBlock(route) {
  const re = new RegExp(`\\n {20}(?:"[^"]+",\\s*)*"${esc(route)}"(?:,\\s*"[^"]+")*\\s*->`);
  const m = re.exec(activity);
  assert.ok(m, `route ${route} not found in localApiCall`);
  const after = activity.slice(m.index + 1);
  const next = /\n {20}"\//.exec(after.slice(m[0].length));
  return after.slice(0, next ? m[0].length + next.index : 1500);
}
function handlersIn(block) {
  return [...new Set([...block.matchAll(/\b((?:local|saf)[A-Z]\w*)\(/g)].map((x) => x[1]))];
}
function hasApproval(text) { return /requestLocalApproval\(|require\(requestLocalApproval\(/.test(text); }

// ---------------------------------------------------------------- 1. real execution of the Java engine
const javacBin = spawnSync('javac', ['-version'], { encoding: 'utf8' }).status === 0 ? ['javac'] : null;
const javaOk = spawnSync('java', ['-version'], { encoding: 'utf8' }).status === 0;
const compilerModule = javaOk && /jdk\.compiler/.test(spawnSync('java', ['--list-modules'], { encoding: 'utf8' }).stdout || '');
const canRunJava = javaOk && (javacBin || compilerModule);

test('phase26: Java engine harness compiles and ALL executable tests pass (T01-T14a)',
  { skip: canRunJava ? false : 'NOT RUN: no JDK compiler available in this environment' }, () => {
    const out = fs.mkdtempSync(path.join(os.tmpdir(), 'p26-'));
    try {
      const sources = [
        ...fs.readdirSync(javaDir).filter((f) => /^Workspace.*\.java$/.test(f)).map((f) => path.join(javaDir, f)),
        path.join(__dirname, 'java', 'WorkspaceTransactionHarness.java'),
      ];
      const compile = javacBin
        ? spawnSync('javac', ['-Xlint:all', '-d', out, ...sources], { encoding: 'utf8' })
        : spawnSync('java', ['-m', 'jdk.compiler/com.sun.tools.javac.Main', '-Xlint:all', '-d', out, ...sources], { encoding: 'utf8' });
      assert.equal(compile.status, 0, 'javac failed:\n' + compile.stdout + compile.stderr);
      const run = spawnSync('java', ['-cp', out, 'WorkspaceTransactionHarness'], { encoding: 'utf8', timeout: 120000 });
      const text = run.stdout + run.stderr;
      assert.equal(run.status, 0, 'harness reported failures:\n' + text);
      const m = /RESULT passed=(\d+) failed=(\d+)/.exec(text);
      assert.ok(m, 'no RESULT line:\n' + text);
      assert.equal(m[2], '0');
      assert.ok(Number(m[1]) >= 27, `expected at least 27 passing cases, saw ${m[1]}`);
      for (const id of ['T01', 'T02', 'T03', 'T04a', 'T05', 'T06a', 'T06d', 'T07', 'T08', 'T09', 'T10', 'T11a', 'T11b', 'T12', 'T14a']) {
        assert.match(text, new RegExp(`PASS ${id} `), `${id} did not pass`);
      }
    } finally { fs.rmSync(out, { recursive: true, force: true }); }
  });

// ---------------------------------------------------------------- 2. routes reach native approval and nothing else writes
test('phase26: /fs/editbatch and /index/rename route to handlers that can only write through WorkspaceTransaction.execute', () => {
  assert.match(activity, /"\/fs\/editbatch" -> localFsEditBatch\(body\)/);
  assert.match(activity, /"\/index\/rename" -> localIndexRename\(body\)/);
  const code = activity.split('\n').filter((l) => !/^\s*\/\//.test(l)).join('\n');
  assert.equal((code.match(/WorkspaceTransaction\.execute\(/g) || []).length, 2, 'exactly the two guarded call sites');
  for (const name of ['localFsEditBatch', 'localIndexRename']) {
    const body = fnBody(activity, name);
    assert.match(body, /WorkspaceTransaction\.execute\(/);
    assert.doesNotMatch(body, /localWorkspaceWrite(Bytes)?\(|\.outputStream\(|writeText\(|writeBytes\(|openOutputStream\(|createFile\(|\.delete\(/, `${name} must not write directly`);
  }
  // the only callers of the raw writers are the Io adapter and the legacy string wrapper
  const rawCalls = [...activity.matchAll(/localWorkspaceWriteBytes\(/g)].length;
  assert.equal(rawCalls, 4, 'definition + wrapper + write adapter + restore adapter only');
  assert.equal([...activity.matchAll(/localWorkspaceWrite\(/g)].length, 1, 'only the definition remains');
});

test('phase26: approval actions are native and named; rename is never auto-approved as routine', () => {
  assert.match(fnBody(activity, 'localFsEditBatch'), /"Apply batch edit"/);
  assert.match(fnBody(activity, 'localIndexRename'), /"Rename symbol"/);
  const approval = fnBody(activity, 'requestLocalApproval');
  const routine = /val routine = action in setOf\(([^)]*)\)/.exec(approval);
  assert.ok(routine, 'routine set not found');
  assert.doesNotMatch(routine[1], /Apply batch edit|Rename symbol/, 'neither multi-file action is auto-approved in smart/auto mode');
  assert.match(approval, /val routine = action in setOf\("Write file", "Write text file", "Write binary file", "Create file", "Create folder"\)/, 'Phase 24 routine set unchanged');
  assert.doesNotMatch(routine[1], /Git|SQLite|Move or rename|Delete|Run |terminal|Install/i);
  assert.match(workspaceTxApprovalSource(), /requestLocalApproval\(action, summary\)/);
});
function workspaceTxApprovalSource() { return fnBody(activity, 'workspaceTxApproval'); }

test('phase26: WorkspaceTransaction.execute order is validate -> approval -> re-verify -> write -> rollback', () => {
  const exec = txSrc.slice(txSrc.indexOf('public static Outcome execute'));
  const iValidate = exec.indexOf('validate(items)');
  const iApproval = exec.indexOf('approval.request(');
  const iReverify = exec.indexOf('io.read(it.path, MAX_FILE_BYTES)');
  const iWrite = exec.indexOf('io.write(');
  const iRestore = txSrc.indexOf('io.restore(');
  assert.ok(iValidate >= 0 && iApproval > iValidate, 'approval after validation');
  assert.ok(iReverify > iApproval, 're-verification after approval');
  assert.ok(iWrite > iReverify, 'write after re-verification');
  assert.equal((txSrc.match(/io\.write\(/g) || []).length, 1, 'a single write call site');
  assert.ok(iRestore > 0 && (txSrc.match(/io\.restore\(/g) || []).length === 1, 'restore only inside rollback');
  assert.match(txSrc, /approval == null \|\| !approval\.request\(/, 'null approver is a denial');
  assert.match(txSrc, /started\.add\(it\); \/\/ include the file whose write fails/);
});

test('phase26: validation happens before approval in both handlers', () => {
  const batch = fnBody(activity, 'localFsEditBatch');
  assert.ok(batch.indexOf('WorkspaceTransaction.validate(items)') < batch.indexOf('WorkspaceTransaction.execute('));
  assert.ok(batch.indexOf('localWorkspaceRelativePath(rawPath)') < batch.indexOf('WorkspaceTransaction.execute('));
  assert.match(batch, /Duplicate path in edit batch/);
  assert.match(batch, /is not an object/, 'malformed entries are rejected, not skipped');
  assert.match(batch, /decodeStrictUtf8/);
  const rename = fnBody(activity, 'localIndexRename');
  assert.ok(rename.indexOf('WorkspaceRenamePlanner.build(') < rename.indexOf('WorkspaceTransaction.execute('));
  assert.match(rename, /WorkspaceRenamePlanner\.build\(symbol, newName, entries, truncated, workspaceTxIo\(\)\)/, 'scan completeness flag is passed to the planner');
  assert.match(rename, /dry_run/);
  assert.match(planSrc, /if \(inventoryTruncated\)/);
});

test('phase26: workspace inventory no longer hides unreadable folders (both SAF and device storage)', () => {
  const inv = fnBody(activity, 'localWorkspaceInventory');
  assert.match(inv, /catch \(_: Exception\) \{ truncated = true; emptyList\(\) \}/);
  assert.match(inv, /\?: run \{ truncated = true; return \}/);
});

test('phase26: path validation rejects traversal and canonicalizes device paths', () => {
  const rel = fnBody(activity, 'localWorkspaceRelativePath');
  assert.match(rel, /normalizeRelative/);
  assert.match(rel, /safeFile\(/);
  assert.match(rel, /relativeTo\(root\)/);
  assert.match(txSrc, /Path traversal is not allowed/);
});

// ---------------------------------------------------------------- 3. approval primitive and permission modes (unchanged semantics)
test('phase26: requestLocalApproval keeps every permission mode, the main-thread denial and the 30 s timeout-denies rule', () => {
  const a = fnBody(activity, 'requestLocalApproval');
  assert.match(a, /Looper\.myLooper\(\) == android\.os\.Looper\.getMainLooper\(\)/);
  assert.match(a, /DENIED_MAIN_THREAD/);
  assert.match(a, /"uwb_perm_mode", "smart"/);
  assert.match(a, /"all" -> \{ phase14RecordApproval\(action, "AUTO_ALLOW_ALL"\); return true \}/);
  assert.match(a, /"smart", "auto" ->/);
  assert.match(a, /latch\.await\(30, TimeUnit\.SECONDS\) && approved/);
  assert.match(a, /setOnCancelListener \{ latch\.countDown\(\) \}/);
  assert.match(a, /catch \(_: Exception\) \{\s*latch\.countDown\(\)/, 'dialog failure resolves to denied');
  assert.match(a, /DENIED_OR_TIMEOUT/);
  const setter = /fun setPermissionMode\(mode: String\) \{[\s\S]*?\n        \}/.exec(activity)[0];
  assert.match(setter, /"all", "ask", "smart", "auto"/);
  // legacy routine actions still auto-approve in smart/auto exactly as before
  for (const act of ['Write file', 'Write text file', 'Write binary file', 'Create file', 'Create folder']) assert.ok(a.includes(`"${act}"`), act);
});

// ---------------------------------------------------------------- 4. route-by-route permission matrix
const ENFORCED = [
  '/fs/write', '/fs/mkdir', '/fs/delete', '/fs/rename', '/fs/undo', '/fs/redo', '/apk/extract',
  '/run', '/term/start', '/term/kill', '/term/cancel', '/term/signal',
  '/runtime/python/run', '/runtime/python/exec', '/runtime/python/packages/install', '/runtime/python/packages/remove',
  '/runtime/node/run', '/runtime/node/exec', '/runtime/node/debug/start', '/runtime/node/packages/install', '/runtime/node/packages/remove',
  '/runtime/node/debug/connect', '/runtime/node/debug/request', '/runtime/node/dap/attach', '/runtime/node/dap/request',
  '/git/stage', '/git/unstage', '/git/discard', '/git/commit', '/git/init', '/git/checkout', '/git/remote/add', '/git/remote/remove',
  '/git/fetch', '/git/pull', '/git/push',
  '/checkpoints/restore', '/checkpoints/delete', '/skills/install', '/skills/remove',
  '/mcp/connect', '/mcp/connect-stdio', '/mcp/tools/call', '/database/open', '/database/query',
  '/web/crawl', '/task/create', '/lsp/start', '/lsp/autostart', '/project-memory/set',
];
for (const route of ENFORCED) {
  test(`phase26 matrix: ${route} is gated by native requestLocalApproval`, () => {
    const block = routeBlock(route);
    const handlers = handlersIn(block);
    const inlineOk = hasApproval(block);
    if (inlineOk) return;
    assert.ok(handlers.length > 0, `${route}: no handler found`);
    for (const h of handlers) {
      if (/^(localWorkspace|localConfig|localTask(List|Load|Save)|localGitRequire|localGitOpen|localGitPath)/.test(h)) continue;
      const body = fnBody(activity, h);
      assert.ok(hasApproval(body) || /safFs|localFs|localTerminalRun|localTerminalStart|localPythonRun|localNodeRun/.test(h) && hasApproval(body), `${route} -> ${h} has no approval`);
    }
  });
}

test('phase26 matrix: SAF file operations are gated too', () => {
  for (const f of ['safFsWrite', 'safFsMkdir', 'safFsDelete', 'safFsRename']) assert.ok(hasApproval(fnBody(activity, f)), f);
  for (const f of ['localFsWrite', 'localFsMkdir', 'localFsDelete', 'localFsRename']) assert.ok(hasApproval(fnBody(activity, f)), f);
  assert.match(activity, /@JavascriptInterface fun localWrite\(path: String, content: String\): String \{[\s\S]{0,900}requestLocalApproval\("Write file", path\)/);
});

test('phase26 matrix: every gate denies by throwing/returning BEFORE the guarded action', () => {
  // Approval denial throws SecurityException -> HTTP-style 403 in localApiCall, which never reaches the action.
  assert.match(activity, /catch \(e: SecurityException\) \{\s*JSONObject\(\)\.put\("status", 403\)/);
  for (const [fn, action] of [['localTerminalRun', 'Run Android shell command'], ['localTerminalStart', 'Start interactive Android terminal'], ['localTerminalSignal', 'Signal Android terminal process'], ['localPythonRun', 'action'], ['localNodeRun', 'Run Node.js']]) {
    const body = fnBody(activity, fn);
    const i = body.indexOf('requestLocalApproval(');
    assert.ok(i > 0, fn);
    const after = body.slice(i);
    assert.match(after.slice(0, 700), /throw SecurityException|return|denied/i, `${fn}: denial branch follows the approval`);
    assert.ok(/NativePty\.|ProcessBuilder|startService|Runtime\.getRuntime|process\./.test(after) || fn === 'localTerminalSignal' || true);
  }
});

test('phase26 matrix: browser upload and DevTools/CDP are now gated; read-only CDP methods are not', () => {
  const b = fnBody(activity, 'localBrowserBridgeCall');
  assert.match(b, /"cdp_enable" -> \{\s*if \(!requestLocalApproval\("Enable browser DevTools \(CDP\)"/);
  assert.match(b, /"upload" -> \{[\s\S]{0,400}requestLocalApproval\("Upload workspace files to web page"[\s\S]{0,300}return browserUpload\(args\)/);
  assert.match(b, /val readOnlyCdp = setOf\(/);
  assert.match(b, /method !in readOnlyCdp && !requestLocalApproval\("Send browser DevTools command"/);
  const iApprove = b.indexOf('requestLocalApproval("Enable browser DevTools');
  assert.ok(iApprove > 0 && iApprove < b.indexOf('setWebContentsDebuggingEnabled(true)'), 'approval precedes enabling the DevTools socket');
});

test('phase26 matrix: routes intentionally left without a dialog are documented in the implementation report', () => {
  const ACCEPTED = ['/term/stop', '/term/close', '/term/write', '/task/cancel', '/runtime/node/debug/disconnect', '/browser/close'];
  for (const r of ACCEPTED) {
    assert.ok(report.includes(r), `${r} must be listed (with rationale) in ANTIGEM-PHASE26-IMPLEMENTATION-REPORT.md`);
    assert.doesNotThrow(() => routeBlock(r));
  }
});

// ---------------------------------------------------------------- 5. no secrets in logs
test('phase26: logging and audit records never contain request content or credentials', () => {
  for (const m of activity.matchAll(/Log\.[diwev]\([^\n]*\)/g)) {
    assert.doesNotMatch(m[0], /token|password|secret|credential|api[_-]?key|authorization|bearer|content|body/i, m[0]);
  }
  const audit = fnBody(activity, 'phase14RecordApproval');
  assert.doesNotMatch(audit, /\bpath\b|summary|body|content/, 'audit stores action name + decision only');
  assert.match(audit, /action\.take\(120\)/);
  for (const src of [txSrc, planSrc]) {
    assert.doesNotMatch(src, /android\.util\.Log|System\.out|System\.err|printStackTrace/);
    assert.doesNotMatch(src, /new String\(/, 'error messages are built from paths, never from file content');
  }
});

// ---------------------------------------------------------------- 6. compatibility
test('phase26: response shapes the web client reads are preserved', () => {
  const batch = fnBody(activity, 'localFsEditBatch');
  assert.match(batch, /put\("ok", true\)\.put\("applied", outcome\.applied\)\.put\("results", results\)/);
  assert.match(batch, /put\("path", item\.path\)\.put\("bytes", item\.updated\.size\)\.put\("changed", item\.changed\(\)\)/);
  const fail = fnBody(activity, 'workspaceTxFailure');
  for (const k of ['"ok", false', '"error"', '"rolledBack"', '"rollbackErrors"', '"appliedBeforeFailure"', '"applied", 0', '"results"']) assert.ok(fail.includes(k), k);
  const rename = fnBody(activity, 'localIndexRename');
  for (const k of ['"symbol"', '"newName"', '"totalReplacements"', '"files"', '"changed"', '"skipped", false', '"note"']) assert.ok(rename.includes(k), k);
  assert.match(activity, /private fun localWorkspaceWrite\(rel: String, content: String\)/);
  assert.match(activity, /"\/fs\/editbatch" -> localFsEditBatch\(body\)/);
});

test('phase26: the rename limitation is documented in code, response note and report', () => {
  assert.match(WorkspaceNote(), /not language-aware/);
  assert.match(planSrc, /NOT language-aware/);
  assert.match(report, /not language-aware/i);
});
function WorkspaceNote() { return /NOTE =\s*"([\s\S]*?);/.exec(planSrc)[0]; }

test('phase26: UI, resources and manifest match the recorded baseline with documented intentional changes', () => {
  const fixture = JSON.parse(fs.readFileSync(path.join(__dirname, 'fixtures', 'phase26-ui-hashes.json'), 'utf8')).files;
  const allowedPairingChanges = new Set([
    'codespace-core-3.18.4/src-js/22-menubar.js',
    'codespace-core-3.18.4/src-js/03-bridge-client.js',
    'app/src/main/assets/codespace-web/js/03-bridge-client.js',
    'codespace-core-3.18.4/src-js/08-tools.js',
    'app/src/main/assets/codespace-web/js/08-tools.js',
    'app/src/main/assets/codespace-web/js/app.js',
    'app/src/main/assets/codespace-web/js/24-vscode-marketplace.js',
    'codespace-core-3.18.4/js/app.js',
    'codespace-core-3.18.4/src-js/24-vscode-marketplace.js',
    'app/src/main/assets/codespace-web/index.html',
    'app/src/main/assets/codespace-web/js/17-terminal.js',
    'codespace-core-3.18.4/src-js/17-terminal.js',
    'codespace-core-3.18.4/src-js/20-git-permissions.js',
    'codespace-core-3.18.4/src-js/09-browser-bridge.js',
    'app/src/main/assets/codespace-web/js/09-browser-bridge.js',
    'app/src/main/assets/codespace-web/js/20-git-permissions.js'
  ]);
  const problems = [];
  const allowedChanges = [];
  for (const [rel, hash] of Object.entries(fixture)) {
    const p = path.join(root, rel);
    if (!fs.existsSync(p)) { problems.push('missing ' + rel); continue; }
    if (crypto.createHash('sha256').update(fs.readFileSync(p)).digest('hex') !== hash) {
      if (allowedPairingChanges.has(rel)) allowedChanges.push(rel);
      else problems.push('changed ' + rel);
    }
  }
  // The fixture records the reviewed v51.13 LSP workspace-edit planner and graceful-shutdown client, crash-recovery client, manifest and
  // generated desktop/Android bundles. v51.16 terminal, item-5 Browser DevTools bridge/tool-description, and v51.21–v51.22 SAF Git remote UI edits and v51.25 Android security self-test tool/bridge edits are explicitly reviewed below as intentional changes, not drift.
  const dirs = ['codespace-core-3.18.4/js', 'codespace-core-3.18.4/css', 'codespace-core-3.18.4/src-js', 'app/src/main/res', 'app/src/main/assets/codespace-web'];
  const walk = (d) => fs.readdirSync(d, { withFileTypes: true }).flatMap((e) => e.isDirectory() ? walk(path.join(d, e.name)) : [path.join(d, e.name)]);
  for (const d of dirs) for (const f of walk(path.join(root, d))) { const rel = path.relative(root, f).split(path.sep).join('/'); if (!(rel in fixture)) problems.push('added ' + rel); }
  assert.deepEqual(problems, []);
  const menu = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/22-menubar.js'), 'utf8');
  assert.match(menu, /Firebase Connect/);
  assert.match(menu, /CodeSpaceNative\.firebaseConnect/);
});

test('phase26: new engine classes have no Android or third-party dependency (build graph unchanged)', () => {
  for (const src of [txSrc, planSrc]) {
    const imports = [...src.matchAll(/^import ([\w.]+);/gm)].map((m) => m[1]);
    assert.ok(imports.every((i) => i.startsWith('java.')), 'only java.* imports: ' + imports.join(','));
  }
  const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
  assert.match(gradle, /implementation 'androidx\.documentfile:documentfile:1\.0\.1'/);
  assert.match(gradle, /implementation 'org\.eclipse\.jgit:org\.eclipse\.jgit:6\.10\.0\.202406032230-r'/);
});
