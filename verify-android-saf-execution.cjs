#!/usr/bin/env node
'use strict';
const fs = require('fs');
const path = require('path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const helper = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidSafExecutionWorkspace.kt'), 'utf8');
const nodeService = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/NodeRuntimeService.kt'), 'utf8');
const checks = [
  ['SAF projects execute from app-private filesDir mirror', /File\(filesRoot, \"saf-execution\"\)/.test(helper) && /File\(identityRoot, \"workspace\"\)/.test(helper)],
  ['SAF tree permission is revalidated before import', /persistedUriPermissions\.any/.test(helper)],
  ['mirror identity is stable per SAF tree URI', /identityFor\(treeUri: String\)/.test(helper)],
  ['Gradle and Maven wrapper launchers regain executable mode in the private mirror', /target\.name in setOf\("gradlew", "mvnw"/.test(helper) && /temp\.setExecutable\(true, false\)/.test(helper)],
  ['sync-in uses SHA-256 baseline manifest', /MessageDigest\.getInstance\("SHA-256"\)/.test(helper) && /readManifest/.test(helper)],
  ['sync-in preserves local edits when SAF remains unchanged', /Local execution changed the mirror while SAF stayed at the baseline/.test(helper)],
  ['divergent local and SAF edits become explicit conflicts', /local project changes conflict with the SAF version/.test(helper)],
  ['sync-out uses restart-safe SHA-256 reconciliation decisions', /SafExportPolicy\.decide/.test(helper) && /SafExportDecision\.ALREADY_APPLIED/.test(helper)],
  ['new local files reconcile an already-completed interrupted SAF create', /baselineHash = oldHash/.test(helper) && /safHash = existingHash/.test(helper)],
  ['SAF conflicts are preserved when both sides diverged', /SafExportDecision\.CONFLICT/.test(helper)],
  ['SAF writes are read-back verified', /SAF write verification failed/.test(helper)],
  ['SAF export rechecks original remote hash immediately before overwriting', /expectedOriginalHash/.test(helper) && /SAF file changed during export preflight/.test(helper)],
  ['SAF cursor path lookup has a hard entry cap', /scannedEntries <= MAX_TREE_ENTRIES/.test(helper)],
  ['failed SAF writes attempt verified rollback', /SAF rollback verification failed/.test(helper)],
  ['path traversal is rejected', /it != "\.\."/.test(helper) && /Execution mirror path escapes workspace/.test(helper)],
  ['symbolic links are rejected in mirror traversal', /isSymbolicLink/.test(helper)],
  ['SAF deletions are never automatically propagated', /removed local file is never interpreted as a request to delete/.test(helper)],
  ['bulky dependency and VCS internals stay in app-private mirror', /node_modules.*\.gradle.*\.codespace-python/.test(helper)],
  ['MainActivity resolves SAF localRoot to execution mirror', /AndroidSafExecutionWorkspace\.root\(this, workspaceIdentity\(\)\)/.test(main)],
  ['SAF virtual workspace root maps to the mirror root', /raw == "saf:\/\/workspace" -> "."/.test(main)],
  ['shell and PTY import mirror before launch', /prepareExecutionWorkspace\(\)/.test(main)],
  ['Python exports results after execution', /Python completed, but some changes could not be synchronized/.test(main)],
  ['background build tasks export results after completion', /Task finished but SAF synchronization has conflicts/.test(main)],
  ['Node service is jailed to the SAF execution mirror', /getString\("saf_execution_root"/.test(nodeService)],
  ['SAF package managers operate on mirrored workspace', /AndroidNodePackageManager\.install\(localRoot, specs\)/.test(main) && /AndroidPythonPackageManager\.install\(localRoot, specs\)/.test(main)],
  ['execution status reports mirror mode', /private-saf-mirror/.test(main)],
  ['SAF import enforces actual stream-byte limits instead of trusting provider length metadata', /readBounded\(it, MAX_FILE_BYTES, \"SAF file \$rel\"\)/.test(helper)],
  ['SAF import enforces actual aggregate byte budget', /actualIncomingBytes \+= bytes\.size/.test(helper) && /actualIncomingBytes <= MAX_TOTAL_BYTES/.test(helper)],
  ['SAF tree traversal has depth and entry-count limits', /MAX_TREE_DEPTH = 64/.test(helper) && /MAX_TREE_ENTRIES = 100_000/.test(helper) && /enumeratedEntries <= MAX_TREE_ENTRIES/.test(helper)],
  ['SAF export bounds local file reads before allocating the complete file', /local\.inputStream\(\)\.use \{ readBounded\(it, MAX_FILE_BYTES/.test(helper)],
  ['SAF export bounds read-back and rollback streams', /readBounded\(it, MAX_FILE_BYTES, \"SAF verification/.test(helper) && /readBounded\(it, MAX_FILE_BYTES, \"SAF rollback verification/.test(helper)],
  ['SAF export directory traversal is lazy and capped by depth and total entries', /Files\.newDirectoryStream\(directory\.toPath\(\)\)/.test(helper) && /entries <= MAX_TREE_ENTRIES/.test(helper) && /depth <= MAX_TREE_DEPTH/.test(helper)],
  ['SAF export file count remains bounded', /result\.size <= MAX_FILES/.test(helper)],
  ['SAF path lookup uses DocumentsContract cursors instead of eager DocumentFile.findFile', /private fun findChild\(/.test(helper) && /DocumentsContract\.buildChildDocumentsUriUsingTree/.test(helper) && !/\.findFile\(/.test(helper)],
  ['SAF import rejects duplicate document names and unknown MIME types', /seenPaths\.add\(rel\)/.test(helper) && /without a usable file\/directory MIME type/.test(helper)],
  ['mirror roots and individual paths reject symlinks', /workspace root cannot be a symbolic link/.test(helper) && /unresolved\.isSymbolicLink\(\)/.test(helper)],
  ['atomic mirror writes use unique temporary files instead of predictable temp paths', /Files\.createTempFile\(parent\.toPath\(\)/.test(helper)],
  ['manifest reads and writes reject symbolic links and use bounded/atomic I/O', /SAF execution manifest cannot be a symbolic link/.test(helper) && /MAX_MANIFEST_BYTES = 16L \* 1024L \* 1024L/.test(helper)],
  ['SAF sync-in enumerates provider children through lazy DocumentsContract cursors', /SafWorkspaceSearchNode\.fromDocument\(context\.contentResolver, tree\.uri, tree\)/.test(helper) && /dir\.visitChildren/.test(helper)],
  ['SAF sync-in no longer eagerly calls DocumentFile.listFiles', !/for \(child in dir\.listFiles\(\)\)/.test(helper)],
  ['SAF sync-in enforces the entry cap during cursor iteration', /enumeratedEntries\+\+/.test(helper) && /enumeratedEntries <= MAX_TREE_ENTRIES/.test(helper)]
];
let failed = 0;
for (const [name, ok] of checks) {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`);
  if (!ok) failed++;
}
console.log(`\n${checks.length - failed}/${checks.length} SAF execution checks passed`);
process.exitCode = failed ? 1 : 0;
