'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const helper = read('app/src/main/java/com/codespace/android/AndroidChildProcessEnvironment.kt');
const mcp = read('app/src/main/java/com/codespace/android/AndroidLocalMcp.kt');
const lsp = read('app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const gradle = read('app/build.gradle');
const checks = [
  ['child-process policy clears inherited environment', /environment\.clear\(\)/.test(helper)],
  ['only validated Android runtime paths are retained', /runtimeKeys[\s\S]*?isTrustedLibraryPath/.test(helper) && /trustedLibraryRoots/.test(helper) && /"\/system_ext\/"/.test(helper)],
  ['LD_PRELOAD is not in the runtime allowlist', !(/private val runtimeKeys\s*=\s*setOf\(([\s\S]*?)\n    \)/.exec(helper)?.[1] || '').includes('LD_PRELOAD')],
  ['child environment key/value/count/total bounds are enforced', /entries\.size <= 64/.test(helper) && /valueBytes <= 8192/.test(helper) && /totalBytes <= 32 \* 1024/.test(helper)],
  ['MCP stdio receives an explicit minimal environment', /AndroidChildProcessEnvironment\.configure\(this, linkedMapOf\([\s\S]*?"HOME"[\s\S]*?"TMPDIR"[\s\S]*?"PATH"/.test(mcp)],
  ['LSP process receives an explicit minimal environment', /AndroidChildProcessEnvironment\.configure\(this, childEnvironment\)/.test(lsp)],
  ['LSP home and temp directories reject symlink escape', /homePath\.startsWith\(workspacePrefix\) && tmpPath\.startsWith\(workspacePrefix\)/.test(lsp) && /Files\.isSymbolicLink\(home\.toPath\(\)\)/.test(lsp)],
  ['background command tasks receive an explicit minimal environment', /AndroidChildProcessEnvironment\.configure\(this, linkedMapOf\([\s\S]*?"CODESPACE_TOOLS_HOME"/.test(main)],
  ['non-PTY terminal command receives explicit environment after policy filtering', /AndroidChildProcessEnvironment\.configure\(this, childEnvironment\)/.test(main)],
  ['terminal input cannot override loader/runtime/app-controlled variables', /upperKey !in setOf\([\s\S]*?"GIT_CONFIG_COUNT"/.test(main) && /"BASH_ENV"/.test(main) && /!upperKey\.startsWith\("LD_"\)/.test(main)],
  ['interactive PTY still constructs a fresh exec environment', /Build a fresh environment\. Never inherit provider keys or other app-process secrets/.test(read('app/src/main/cpp/native-pty.cpp'))],
  ['release metadata advanced to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)],
];
let failed = 0;
let passed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; else passed++; }
const output = path.join(require('node:os').tmpdir(), 'codespace-child-env-test.jar');
const compile = spawnSync('kotlinc', [
  path.join(root, 'app/src/main/java/com/codespace/android/AndroidChildProcessEnvironment.kt'),
  path.join(root, 'tests/kotlin/AndroidChildProcessEnvironmentTest.kt'),
  '-include-runtime', '-d', output
], { encoding: 'utf8', timeout: 60000 });
if (compile.status !== 0) {
  console.log('FAIL Kotlin child-environment harness compilation');
  if (compile.stdout) process.stdout.write(compile.stdout);
  if (compile.stderr) process.stderr.write(compile.stderr);
  failed++;
} else {
  const run = spawnSync('java', ['-jar', output], { encoding: 'utf8', timeout: 15000 });
  if (run.status !== 0) {
    console.log('FAIL Kotlin child-environment harness execution');
    if (run.stdout) process.stdout.write(run.stdout);
    if (run.stderr) process.stderr.write(run.stderr);
    failed++;
  } else {
    process.stdout.write(run.stdout);
  }
}
console.log(`${passed}/${checks.length} process-isolation source checks passed`);
process.exitCode = failed ? 1 : 0;
