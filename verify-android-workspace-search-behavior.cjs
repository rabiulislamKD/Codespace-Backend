#!/usr/bin/env node
'use strict';
const { spawnSync } = require('node:child_process');
const path = require('node:path');
const os = require('node:os');
const fs = require('node:fs');
const root = __dirname;
const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), 'codespace-workspace-search-'));
const output = path.join(tempDir, 'workspace-search-tests.jar');
const sources = [
  'android-tests/android-stubs/android/net/Uri.kt',
  'android-tests/android-stubs/android/database/Cursor.kt',
  'android-tests/android-stubs/android/content/ContentResolver.kt',
  'android-tests/android-stubs/android/provider/DocumentsContract.kt',
  'android-tests/android-stubs/androidx/documentfile/provider/DocumentFile.kt',
  'app/src/main/java/com/codespace/android/WorkspaceContentSearch.kt',
  'app/src/main/java/com/codespace/android/SafWorkspaceSearchNode.kt',
  'android-tests/WorkspaceContentSearchTest.kt'
].map(file => path.join(root, file));
try {
  const compile = spawnSync('kotlinc', [...sources, '-include-runtime', '-d', output], {
    cwd: root, encoding: 'utf8', maxBuffer: 8 * 1024 * 1024
  });
  if (compile.error) throw compile.error;
  if (compile.stdout) process.stdout.write(compile.stdout);
  if (compile.stderr) process.stderr.write(compile.stderr);
  if (compile.status !== 0) process.exitCode = compile.status ?? 1;
  else {
    const run = spawnSync('java', ['-jar', output], {
      cwd: root, encoding: 'utf8', maxBuffer: 8 * 1024 * 1024
    });
    if (run.stdout) process.stdout.write(run.stdout);
    if (run.stderr) process.stderr.write(run.stderr);
    if (run.error) throw run.error;
    process.exitCode = run.status ?? 1;
  }
} catch (error) {
  console.error(`Workspace search behavior tests could not run: ${error.message}`);
  process.exitCode = 1;
} finally {
  fs.rmSync(tempDir, { recursive: true, force: true });
}
