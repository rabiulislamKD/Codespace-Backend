'use strict';
/* Source-level acceptance checks for the SAF Termux Git bridge.
 *
 * The executable policy itself has a plain-JVM test harness at
 * tools/termux-git-policy-test/TermuxGitPolicyTest.kt (57 assertions).
 * These tests prove the Android/JS wiring cannot silently fall back to the
 * SAF execution mirror, cannot expose a generic shell, keeps JGit for Local,
 * and retains the existing OpenCode retry fix.
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..', '..');
const read = p => fs.readFileSync(path.join(root, p), 'utf8');

const bridge = read('app/src/main/java/com/codespace/android/AndroidTermuxGit.kt');
const policy = read('app/src/main/java/com/codespace/android/TermuxGitPolicy.kt');
const runtime = read('app/src/main/java/com/codespace/android/AndroidOpenCodeRuntime.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const tools = read('codespace-core-3.18.4/src-js/08-tools.js');
const browser = read('codespace-core-3.18.4/src-js/09-browser-bridge.js');
const client = read('codespace-core-3.18.4/src-js/03-bridge-client.js');
const composer = read('codespace-core-3.18.4/src-js/19-activitybar-composer.js');
const bundle = read('app/src/main/assets/codespace-web/js/app.js');

function functionBody(source, name) {
  const start = source.indexOf('private fun ' + name + '(');
  assert.ok(start >= 0, 'missing function ' + name);
  const next = source.indexOf('\n    private fun ', start + 10);
  return source.slice(start, next > 0 ? next : start + 12000);
}

test('saf-git-01 uses the existing Termux RUN_COMMAND transport', () => {
  assert.match(bridge, /AndroidOpenCodeRuntime\.runTermuxCommand/);
  assert.match(bridge, /TERMUX_GIT_PATH = "\/data\/data\/com\.termux\/files\/usr\/bin\/git"/);
  assert.match(bridge, /AndroidOpenCodeRuntime\.TERMUX_HOME/);
});

test('saf-git-02 never assembles arbitrary shell or uses ProcessBuilder', () => {
  assert.doesNotMatch(bridge, /ProcessBuilder|Runtime\.getRuntime|bash\s+-lc|sh\s+-c|\bsu\s+-c/);
  assert.match(bridge, /arrayOf\(/);
  assert.match(bridge, /commandArgs\.toTypedArray\(\)/);
});

test('saf-git-03 resolves the live SAF path and rejects the execution mirror', () => {
  assert.match(bridge, /persistedUriPermissions/);
  assert.match(bridge, /AndroidOpenCodeWorkspace\.resolve/);
  assert.match(bridge, /saf-mirror/);
  assert.match(bridge, /execution mirror is not a Git repository/);
  assert.doesNotMatch(bridge, /AndroidSafExecutionWorkspace|syncIn|syncOut/);
});

test('saf-git-04 validates canonical shared-storage paths before every execution', () => {
  assert.match(bridge, /canonicalFile/);
  assert.match(bridge, /isDirectory/);
  assert.match(bridge, /\/storage\/emulated\/0/);
  assert.match(bridge, /runForSelectedWorkspace/);
  assert.match(bridge, /resolveSafWorkspace\(context, prefs\)/);
});

test('saf-git-05 detects repositories, linked worktrees and ambiguous ancestors', () => {
  assert.match(policy, /fun repoState/);
  assert.match(policy, /isLinkedWorktree/);
  assert.match(policy, /ambiguousAncestor/);
  assert.match(policy, /findAncestorRepository/);
  assert.match(policy, /nestedRepositories/);
});

test('saf-git-06 never initializes a repository implicitly', () => {
  const initSites = main.match(/safGitRun\(listOf\("init"\)/g) || [];
  assert.equal(initSites.length, 1, 'only the explicit approved init route may run git init');
  assert.match(functionBody(main, 'safGitInit'), /safGitApproval\("Initialize Git repository"/);
  assert.match(functionBody(main, 'safGitStatus'), /isRepo", false/);
});

test('saf-git-07 routes SAF status/diff/log/branches through Termux and keeps JGit for Local', () => {
  assert.match(functionBody(main, 'localGitStatus'), /if \(hasSafWorkspace\(\)\) return safGitStatus\(\)/);
  assert.match(functionBody(main, 'localGitDiff'), /if \(hasSafWorkspace\(\)\) return safGitDiff\(body\)/);
  assert.match(functionBody(main, 'localGitLog'), /if \(hasSafWorkspace\(\)\) return safGitLog\(body\)/);
  assert.match(functionBody(main, 'localGitBranches'), /if \(hasSafWorkspace\(\)\) return safGitBranches\(\)/);
  assert.match(main, /localGitRequireWorkspace/);
  assert.match(main, /Native JGit is used only for the app-private Local workspace/);
});

test('saf-git-08 supports read-only show, rev-parse and remote inventory', () => {
  assert.match(functionBody(main, 'safGitShow'), /mutableListOf\("show"/);
  assert.match(functionBody(main, 'safGitRevParse'), /rev-parse/);
  assert.match(functionBody(main, 'safGitRemotes'), /remote", "-v/);
  assert.match(functionBody(main, 'safGitRemotes'), /safGitMaskRemoteUrl/);
  assert.match(policy, /"show"/);
  assert.match(policy, /"rev-parse"/);
});

test('saf-git-09 write operations require native approval and are audited', () => {
  const writes = ['safGitStage', 'safGitUnstage', 'safGitDiscard', 'safGitCommit', 'safGitInit',
    'safGitCheckout', 'safGitSwitch', 'safGitBranchCreate', 'safGitBranchDelete', 'safGitRestore',
    'safGitMerge', 'safGitReset', 'safGitRemoteAdd', 'safGitRemoteRemove'];
  for (const name of writes) assert.match(functionBody(main, name), /safGitApproval\(/, name + ' must request approval');
  assert.match(main, /requestLocalApproval/);
  assert.match(main, /phase14RecordApproval/);
});

test('saf-git-10 blocks destructive Git operations while permitting only guarded remote sync', () => {
  assert.doesNotMatch(policy, /"clean"/);
  assert.match(policy, /--hard/);
  assert.match(policy, /"fetch" -> if \(kind == Kind.WRITE\) validateFetch/);
  assert.match(policy, /"push" -> if \(kind == Kind.WRITE\) validatePush/);
  assert.match(functionBody(main, 'localGitFetch'), /if \(hasSafWorkspace\(\)\) return safGitFetch\(body\)/);
  assert.match(functionBody(main, 'localGitPull'), /if \(hasSafWorkspace\(\)\) return safGitPull\(body\)/);
  assert.match(functionBody(main, 'localGitPush'), /if \(hasSafWorkspace\(\)\) return safGitPush\(body\)/);
  assert.doesNotMatch(functionBody(main, 'safGitPush'), /--force/);
  assert.match(functionBody(main, 'safGitReset'), /Hard resets and destructive resets are blocked/);
  assert.match(functionBody(main, 'safGitBranchDelete'), /branch", "-d"/);
});

test('saf-git-11 rejects argument injection, path traversal and unsafe refs', () => {
  assert.doesNotMatch(policy, /allowed(Read|Write) = setOf\([^)]*"clean"/s);
  assert.match(policy, /private fun validateFetch/);
  assert.match(policy, /private fun validatePush/);
  assert.match(policy, /validateArgs/);
  assert.match(policy, /isSafePathspec/);
  assert.match(policy, /isSafeRefName/);
  assert.match(policy, /isSafeCommitish/);
  assert.match(policy, /rawUserInfo == null/);
});

test('saf-git-12 reports structured stdout/stderr/exit/runtime metadata', () => {
  for (const key of ['"ok"', '"exitCode"', '"stdout"', '"stderr"', '"state"', '"elapsedMs"',
    '"workspacePath"', '"operationId"', '"runtime"', '"timeoutMs"', '"timedOut"', '"cancelled"']) {
    assert.ok(bridge.includes(key), 'missing result field ' + key);
  }
  assert.match(bridge, /"runtime", "termux_git"/);
});

test('saf-git-13 has cooperative cancellation with honest process semantics', () => {
  assert.match(runtime, /cancelFlag/);
  assert.match(runtime, /TermuxState\.CANCELLED/);
  assert.match(bridge, /fun cancel\(/);
  assert.match(bridge, /fun cancelAll\(/);
  assert.match(bridge, /no public process handle/);
  assert.match(main, /"\/git\/cancel"/);
});

test('saf-git-14 prevents conflicting writes with single-flight locking', () => {
  assert.match(bridge, /ReentrantLock/);
  assert.match(bridge, /tryLock\(\)/);
  assert.match(bridge, /"BUSY"/);
  assert.match(bridge, /writeLocks/);
});

test('saf-git-15 exposes the new audited agent tool and device routing', () => {
  assert.match(tools, /name: 'git_operation'/);
  assert.match(tools, /operation: \{ type: 'string', enum:/);
  assert.match(browser, /case 'git_operation'/);
  assert.match(browser, /bcall\('\/git\/operation'/);
  assert.match(client, /git\\\/\(status\|diff\|log\|show\|rev-parse/);
  assert.match(client, /operation\|cancel\|active/);
  assert.match(bundle, /name: 'git_operation'/);
  assert.match(bundle, /case 'git_operation'/);
});

test('saf-git-16 reports separate runtime capabilities, not OpenCode-as-shell', () => {
  for (const name of ['termux_opencode', 'termux_git_saf', 'termux_generic_shell',
    'codespace_android_shell', 'codespace_node', 'codespace_python', 'saf_file_access']) {
    assert.ok(main.includes('row("' + name + '"'), 'missing capability row ' + name);
  }
  assert.match(main, /No generic Termux shell execution endpoint is enabled/);
  assert.doesNotMatch(main, /termuxState == "OK" && !saf/);
  assert.doesNotMatch(main, /termuxInstalled && termuxPermission && termuxState == "OK" && !saf/);
});

test('saf-git-17 uses one authoritative Android shell/Bash resolution', () => {
  assert.match(main, /private fun androidShellStatus\(\)/);
  assert.match(main, /private fun androidShellExecutable\(shell: String\)/);
  assert.match(main, /androidBashExecutable\(\)/);
  assert.match(main, /androidShellStatus\(\)\.optString\("executable"/);
  assert.match(main, /Bundled Bash is reported only when its verified executable actually exists/);
});

test('saf-git-18 keeps app-private Node, Python and SAF sync behavior intact', () => {
  assert.match(main, /private fun localNodeTerminalList\(\)/);
  assert.match(main, /private fun localPython|pythonReady/);
  assert.match(read('app/src/main/java/com/codespace/android/AndroidOpenCodeWorkspace.kt'), /fun syncIn/);
  assert.match(read('app/src/main/java/com/codespace/android/AndroidOpenCodeWorkspace.kt'), /fun syncOut/);
  assert.match(read('app/src/main/java/com/codespace/android/AndroidSafExecutionWorkspace.kt'), /class AndroidSafExecutionWorkspace|object AndroidSafExecutionWorkspace/);
});

test('saf-git-19 preserves the verified OpenCode retry-event fix', () => {
  assert.match(composer, /if \(typ === 'retry'\)/);
  assert.match(composer, /provider-retry-scheduled/);
  assert.match(bundle, /if \(typ === 'retry'\)/);
  assert.match(bundle, /provider-retry-scheduled/);
});

test('saf-git-20 keeps credentials in Termux, pins SSH host keys and never uses the SAF mirror as a Git path', () => {
  assert.match(policy, /isSafeRemoteUrl/);
  assert.match(main, /safGitMaskRemoteUrl/);
  assert.match(bridge, /credential\.helper=store/);
  assert.match(bridge, /PasswordAuthentication=no/);
  assert.match(bridge, /UserKnownHostsFile=\/data\/data\/com\.termux\/files\/home\/\.ssh\/known_hosts/);
  assert.match(bridge, /GIT_EXEC_PATH/);
  assert.doesNotMatch(bridge, /put\(\"token\"|privateKeyBytes|privateKeyPem/i);
  assert.doesNotMatch(bridge, /mirrorRoot|mirrorPath|AndroidSafExecutionWorkspace/);
});
