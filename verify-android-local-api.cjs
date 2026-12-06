const fs = require('fs');
const path = require('path');
const root = __dirname;
const kotlin = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/03-bridge-client.js'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['Android app version label updated', gradle.includes("3.19.1-android-v51.27'")],
  ['native local bridge route dispatch', bridge.includes("codespace-native://local") && bridge.includes('CodeSpaceNative.localApiCall')],
  ['session save', kotlin.includes('"/sessions/save" -> localSessionSave(body)')],
  ['session list', kotlin.includes('"/sessions/list" -> localSessionList()')],
  ['session get', kotlin.includes('"/sessions/get" -> localSessionGet')],
  ['session delete', kotlin.includes('"/sessions/delete" -> localSessionDelete')],
  ['session id validation', kotlin.includes('^[A-Za-z0-9_-]{4,64}$')],
  ['session size bound', kotlin.includes('8 * 1024 * 1024')],
  ['project memory read', kotlin.includes('"/project-memory/get" -> localProjectMemoryGet()')],
  ['project memory write approval', kotlin.includes('requestLocalApproval("Save project memory"')],
  ['project memory entry bound', kotlin.includes('incoming.length() <= 80')],
  ['filesystem search', kotlin.includes('"/fs/search" -> if (hasSafWorkspace()) safFsSearch') && kotlin.includes('else localFsSearch')],
  ['filesystem search file bound', kotlin.includes('++scanned > 400')],
  ['filesystem path confinement retained', kotlin.includes('candidate.canonicalFile') && kotlin.includes('Path escapes active workspace')],
  ['unsupported API explicit 501', kotlin.includes('UnsupportedOperationException') && kotlin.includes('put("status", 501)')],
  ['file history undo/redo routes', kotlin.includes('"/fs/history" -> localFsHistory') && kotlin.includes('"/fs/undo" -> localFsUndoRedo') && kotlin.includes('"/fs/redo" -> localFsUndoRedo') && kotlin.includes('undo.length() > 10')],
  ['native config get/set', kotlin.includes('"/config/get" -> localConfigGet()') && kotlin.includes('"/config/set" -> localConfigSet(body)')],
  ['project understanding and draft memory', kotlin.includes('"/project/understand" -> localProjectUnderstand()') && kotlin.includes('"/project/understand/draft-memory" -> localProjectUnderstandDraft()')],
  ['bounded local code index', kotlin.includes('"/index/rebuild" -> localIndexRebuild()') && kotlin.includes('"/index/search" -> localIndexSearch(body)') && kotlin.includes('Workspace files changed since the last index build') && kotlin.includes('"/index/related" -> localIndexRelated(body)') && kotlin.includes('"/index/map" -> localIndexMap()')],
  ['native task lifecycle', kotlin.includes('"/task/create" -> localTaskCreate(body)') && kotlin.includes('"/task/list" -> localTaskList()') && kotlin.includes('"/task/cancel" -> localTaskCancel')],
  ['approved command and test task execution', kotlin.includes('setOf("index_rebuild", "diagnostics", "command", "tests"') && kotlin.includes('requestLocalApproval("Start Android background task') && kotlin.includes('ProcessBuilder("/system/bin/sh", "-c", command)')],
  ['task process cancellation and bounded output', kotlin.includes('localTaskProcesses') && kotlin.includes('destroyForcibly()') && kotlin.includes('output.length > 240_000')],
  ['Android Local skills, MCP, SQLite, and crawler routes', ['"/skills/install"', '"/mcp/connect-stdio"', '"/database/query"', '"/web/crawl"'].every(x => kotlin.includes(x))],
  ['background task retry and crawl persistence', kotlin.includes('"/task/retry" -> localTaskRetry(body)') && kotlin.includes('retryOf') && kotlin.includes('web_crawl') && kotlin.includes('savedParams')],
  ['native LSP cancellation route', kotlin.includes('"/lsp/cancel" -> AndroidLanguageServerHost.cancelRequest')],
  ['native streaming transport', kotlin.includes('startNativeHttp(id: String') && kotlin.includes('emitNativeHttp(id, "chunk"')],
  ['native streaming cancellation', kotlin.includes('cancelNativeHttp(id: String)') && kotlin.includes('connection?.disconnect()')],
  ['native HTTP restriction', kotlin.includes('protocol == "https" || (protocol == "http"')],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`${checks.length - failed}/${checks.length} Android Local API checks passed`);
process.exitCode = failed ? 1 : 0;
