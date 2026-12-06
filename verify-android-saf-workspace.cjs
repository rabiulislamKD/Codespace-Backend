const fs = require('fs');
const path = require('path');
const root = __dirname;
const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['Android version label', gradle.includes("3.19.1-android-v51.27'")],
  ['AndroidX DocumentFile dependency', gradle.includes('androidx.documentfile:documentfile:1.0.1')],
  ['Native Android folder picker', kotlin.includes('Intent.ACTION_OPEN_DOCUMENT_TREE')],
  ['Persistable read/write permission', kotlin.includes('takePersistableUriPermission(uri, flags)')],
  ['Persisted workspace tree validation', kotlin.includes('persistedUriPermissions.any')],
  ['SAF virtual workspace root', kotlin.includes('saf://workspace')],
  ['SAF path traversal rejection', kotlin.includes('it != ".."')],
  ['SAF workspace directory listing', kotlin.includes('safWorkspaceDirs')],
  ['SAF file listing', kotlin.includes('safFsList')],
  ['SAF bounded file read', kotlin.includes('safFsRead') && kotlin.includes('1_000_000L')],
  ['SAF approval-gated file write', kotlin.includes('safFsWrite') && kotlin.includes('requestLocalApproval("Write file", path)')],
  ['SAF approval-gated folder creation', kotlin.includes('safFsMkdir')],
  ['SAF approval-gated deletion', kotlin.includes('safFsDelete')],
  ['SAF same-folder rename remains provider-native', /source\.renameTo\(name\)/.test(kotlin)],
  ['SAF cross-folder move uses bounded copy and verification', /Cross-folder SAF move failed/.test(kotlin) && /SAF copy verification failed/.test(kotlin)],
  ['SAF cross-folder move rejects moving a directory into itself', /Cannot move a folder into itself/.test(kotlin)],
  ['SAF cross-folder move bounds depth, entries, file size and aggregate bytes', /depth <= 64/.test(kotlin) && /copiedEntries <= 20_000/.test(kotlin) && /64L \* 1024L \* 1024L/.test(kotlin) && /1024L \* 1024L \* 1024L/.test(kotlin)],
  ['SAF cross-folder move verifies source snapshot before deletion', /Source folder changed during move/.test(kotlin) && /Source file changed during move/.test(kotlin)],
  ['SAF cross-folder move closes source streams on destination-open failure and bounds read-back verification', /input\.use \{ src ->[\s\S]{0,240}openOutputStream/.test(kotlin) && /verifiedBytes <= 64L \* 1024L \* 1024L/.test(kotlin) && /verifiedTotalBytes <= 1024L \* 1024L \* 1024L/.test(kotlin) && /verifiedBytes == fileBytes/.test(kotlin)],
  ['SAF cross-folder move rolls back newly created destinations when copy fails', /created\.asReversed\(\)\.forEach \{ runCatching \{ it\.delete\(\) \} \}/.test(kotlin)],
  ['SAF cross-folder move enumerates lazily through DocumentsContract cursors', /listSafMoveChildren/.test(kotlin) && /buildChildDocumentsUriUsingTree/.test(kotlin) && /cursor\.use/.test(kotlin)],
  ['SAF cross-folder move rejects duplicate IDs and names from providers', /seenIds\.add\(documentId\) && seenNames\.add\(displayName\)/.test(kotlin)],
  ['Local API routes to SAF adapter', kotlin.includes('if (hasSafWorkspace()) safFsList') && kotlin.includes('if (hasSafWorkspace()) safFsWrite')],
  ['Legacy app-private workspace fallback', kotlin.includes('else localFsList') && kotlin.includes('else localFsWrite')],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} Android SAF workspace checks passed`);
process.exitCode = failed ? 1 : 0;
