const fs = require('fs');
const path = require('path');
const src = fs.readFileSync(path.join(__dirname, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const checks = [
  ['checkpoint list route', '"/checkpoints/list" -> localCheckpointList()'],
  ['checkpoint create route', '"/checkpoints/create" -> localCheckpointCreate'],
  ['checkpoint compare route', '"/checkpoints/compare" -> localCheckpointCompare'],
  ['checkpoint restore route', '"/checkpoints/restore" -> localCheckpointRestore'],
  ['checkpoint delete route', '"/checkpoints/delete" -> localCheckpointDelete'],
  ['SHA-256 content comparison', 'MessageDigest.getInstance("SHA-256")'],
  ['zip entry path traversal guard', '!name.split(\'/\').any { it == ".."'],
  ['secret and dependency exclusions', 'checkpointExcluded(path: String)'],
  ['per-file bounded zip read', 'checkpointReadEntry(zip, checkpointMaxFileBytes)'],
  ['total archive size limit', 'checkpointMaxTotalBytes'],
  ['automatic safety checkpoint before restore', 'localCheckpointCreate("Safety before restore of $id", true)'],
  ['restore requires native approval', 'requestLocalApproval("Restore workspace checkpoint"'],
  ['added-file deletion requires complete comparison', 'Cannot delete later-added files because the checkpoint or current scan is incomplete'],
  ['SAF workspace restoration', 'safParentAndName'],
  ['app-private path jail', 'val target = safeFile(path); target.parentFile?.mkdirs()'],
  ['checkpoint metadata listing', '"checkpoints", rows'],
];
let failed = 0;
for (const [name, needle] of checks) { const ok = src.includes(needle); console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} checkpoint source checks passed`);
process.exitCode = failed ? 1 : 0;
