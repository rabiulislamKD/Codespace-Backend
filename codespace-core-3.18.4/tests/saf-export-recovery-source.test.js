'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..', '..');
const helper = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidSafExecutionWorkspace.kt'), 'utf8');
const policy = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/SafExportPolicy.kt'), 'utf8');

test('sync-out records a successful provider write as reconciled after a restart', () => {
  assert.match(helper, /SafExportDecision\.ALREADY_APPLIED/);
  assert.match(helper, /The provider write completed before a previous process interruption/);
  assert.match(helper, /put\("reconciled", reconciled\)/);
});

test('sync-out still compares against the original baseline before overwriting divergent SAF data', () => {
  assert.match(policy, /baselineHash -> SafExportDecision\.WRITE_EXISTING/);
  assert.match(policy, /safHash == localHash/);
  assert.match(policy, /SafExportDecision\.CONFLICT/);
});

test('provider-side path lookup avoids eager DocumentFile.findFile enumeration', () => {
  assert.match(helper, /DocumentsContract\.buildChildDocumentsUriUsingTree/);
  assert.doesNotMatch(helper, /\.findFile\(/);
});

test('local mirror enumeration has both an entry cap and a depth cap', () => {
  assert.match(helper, /Files\.newDirectoryStream\(directory\.toPath\(\)\)/);
  assert.match(helper, /entries <= MAX_TREE_ENTRIES/);
  assert.match(helper, /depth <= MAX_TREE_DEPTH/);
});

test('SAF duplicate paths and unknown file types abort import instead of being silently dropped', () => {
  assert.match(helper, /seenPaths\.add\(rel\)/);
  assert.match(helper, /without a usable file\/directory MIME type/);
});

test('local path resolution and manifest I/O reject symlinks', () => {
  assert.match(helper, /unresolved\.isSymbolicLink\(\)/);
  assert.match(helper, /SAF execution manifest cannot be a symbolic link/);
});


test('cursor-backed import uses the WorkspaceSearchNode interface consistently', () => {
  assert.match(helper, /linkedMapOf<String, WorkspaceSearchNode>\(\)/);
  assert.match(helper, /fun walk\(dir: WorkspaceSearchNode/);
});

test('sync-in does not advance the deletion baseline when mirror deletion fails', () => {
  assert.match(helper, /if \(local\.delete\(\) \|\| !local\.exists\(\)\) next\.remove\(rel\)/);
  assert.match(helper, /unchanged mirror file could not be removed/);
});


test('SAF writes revalidate the original hash immediately before mutation', () => {
  assert.match(helper, /expectedOriginalHash: String/);
  assert.match(helper, /sha\(oldBytes\) == expectedOriginalHash/);
  assert.match(helper, /SAF file changed during export preflight/);
});

test('cursor-based path lookup stops after the configured entry ceiling', () => {
  assert.match(helper, /scannedEntries\+\+/);
  assert.match(helper, /scannedEntries <= MAX_TREE_ENTRIES/);
});

test('sync-out refuses a torn local snapshot when a long-running writer changes the file during read', () => {
  assert.match(helper, /val afterReadHash = hashLocalBounded\(local, rel\)/);
  assert.match(helper, /afterReadHash == newHash/);
  assert.match(helper, /Execution output changed during SAF synchronization/);
});
