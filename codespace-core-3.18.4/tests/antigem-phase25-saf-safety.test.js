const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '..', '..');
const workspace = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidOpenCodeWorkspace.kt'), 'utf8');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');

test('phase25: SAF sync no longer recursively deletes the active mirror', () => {
  assert.doesNotMatch(workspace, /root\.deleteRecursively\s*\(/);
  assert.match(workspace, /Incremental refresh/);
});

test('phase25: hidden project files are not globally filtered', () => {
  assert.doesNotMatch(workspace, /name\.startsWith\("\."\)/);
  assert.match(workspace, /if \(name == MANIFEST\) continue/);
});

test('phase25: corrupt sync manifest stops sync-in and sync-out', () => {
  assert.match(workspace, /manifestIsValid\(root\)/);
  assert.match(workspace, /Sync manifest is corrupt; refusing to overwrite workspace data/);
  assert.match(workspace, /Sync manifest is corrupt; refusing to write to SAF workspace/);
});

test('phase25: unreadable SAF target cannot be treated as a safe overwrite', () => {
  assert.match(workspace, /could not verify existing SAF file/);
  assert.match(workspace, /SAF provider returned no input stream/);
  assert.match(workspace, /SAF provider returned no output stream/);
});

test('phase25: untracked OpenCode-created files only export when SAF path is absent', () => {
  assert.match(workspace, /OpenCode-created files have no baseline entry/);
  assert.match(workspace, /untracked mirror file collides with an existing SAF entry/);
});

test('phase25: batch edits reject duplicate paths and attempt reverse-order rollback', () => {
  // Phase 26 moved the write/rollback engine into WorkspaceTransaction (pure Java, executed by
  // tests/java). The guarantees this Phase 25 test protected must still hold at the new location.
  const start = activity.indexOf('private fun localFsEditBatch');
  const end = activity.indexOf('private fun localIndexRename', start);
  const batch = activity.slice(start, end);
  assert.match(batch, /seen\.add\(rel\.lowercase\(\)\)/);
  assert.match(batch, /WorkspaceTransaction\.execute\(/);
  const tx = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/WorkspaceTransaction.java'), 'utf8');
  assert.match(tx, /started\.size\(\) - 1; i >= 0; i--/);
  assert.match(tx, /rollbackErrors/);
});
