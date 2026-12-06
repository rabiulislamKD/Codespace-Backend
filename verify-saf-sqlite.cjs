const fs = require('fs');
const path = require('path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const db = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLocalDatabase.kt'), 'utf8');
const saf = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidSafExecutionWorkspace.kt'), 'utf8');
const checks = [
  ['SQLite database capability is advertised for SAF workspaces', main.includes('.put("sqliteDatabase", true).put("sqliteDatabaseSafMirror", hasSafWorkspace())')],
  ['SQLite database routes use SAF-aware lifecycle handlers', ['localDatabaseList()', 'localDatabaseOpen(body)', 'localDatabaseClose(body)', 'localDatabaseQuery(body)', 'localDatabaseSchema(body)'].every(x => main.includes(x))],
  ['SAF database import runs before opening', main.includes('if (hasSafWorkspace()) {\n            require(!AndroidLocalDatabase.hasOpen(localRoot))') && main.includes('prepareExecutionWorkspace()\n        }\n        val opened = AndroidLocalDatabase.open')],
  ['SAF database size is bounded to the mirror file limit', main.includes('64L * 1024L * 1024L') && saf.includes('private const val MAX_FILE_BYTES = 64L * 1024L * 1024L')],
  ['SAF SQLite creation is exported before success', main.includes('if (hasSafWorkspace() && create)') && main.includes('val sync = finishExecutionWorkspace()')],
  ['SQLite write queries close and sync before reopening', main.includes('if (hasSafWorkspace() && !readOnly)') && main.includes('AndroidLocalDatabase.close(localRoot, name, localDatabaseMaxBytes)') && main.includes('AndroidLocalDatabase.open(localRoot, name, false, localDatabaseMaxBytes)')],
  ['SAF write conflicts leave database closed', main.includes('The database remains closed until the conflict is resolved.')],
  ['SAF close returns explicit sync status', main.includes('closed.put("workspaceSync", sync).put("syncOk", sync.optBoolean("ok", false))')],
  ['SAF execution is blocked while a SQLite handle is open', main.includes('Close the open SQLite database before starting another SAF workspace execution.')],
  ['background mirror sync is blocked while SQLite is open', main.includes('AndroidLocalDatabase.hasOpen(localRoot) || !nativeDone')],
  ['database manager serializes open/query/close/schema operations', ['@Synchronized fun open(', '@Synchronized fun close(', '@Synchronized fun query(', '@Synchronized fun schema('].every(x => db.includes(x))],
  ['database handle tracking is scoped to workspace data directory', db.includes('fun hasOpen(workspace: File)') && db.includes('it.startsWith(base.path + File.separator)')],
  ['SQLite WAL checkpoint attempted before close', db.includes('PRAGMA wal_checkpoint(TRUNCATE)')],
  ['SQLite sidecars prevent unsafe open or export', db.includes('external SQLite WAL/SHM sidecar') && db.includes('sidecar files remain after close')],
  ['oversized databases can still be closed before a safe sync refusal', db.includes('enforceSize = false') && db.includes('sync-out will then fail safely')],
  ['SAF mirror includes database directory for controlled sync', !saf.includes('".codespace-data"') && saf.includes('EXCLUDED_MIRROR_DIRECTORIES')],
  ['local workspace keeps original 128 MB database limit', db.includes('private const val MAX_DATABASE_BYTES = 128L * 1024L * 1024L') && main.includes('else 128L * 1024L * 1024L')],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} SAF SQLite checks passed`);
process.exitCode = failed ? 1 : 0;
