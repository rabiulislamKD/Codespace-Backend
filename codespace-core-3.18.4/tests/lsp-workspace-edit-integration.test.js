'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const root = path.join(__dirname, '../..');
const ui = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'), 'utf8');
const manifest = JSON.parse(fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/manifest.json'), 'utf8'));
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const host = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8');
const bridge = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/03-bridge-client.js'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
function functionBody(name, nextName) {
  const start = ui.indexOf('function ' + name);
  assert.notEqual(start, -1, `${name} exists`);
  const end = nextName ? ui.indexOf('function ' + nextName, start + 1) : ui.length;
  return ui.slice(start, end < 0 ? ui.length : end);
}

test('server applyEdit, rename and code actions share one workspace-edit function', () => {
  assert.ok(ui.includes("method==='workspace/applyEdit'"));
  assert.ok(ui.includes('androidLspApplyWorkspaceEdit(session,params.edit||{}'));
  assert.ok(ui.includes("androidLspApplyWorkspaceEdit(session,value,{label:'Rename symbol'})"));
  assert.ok(ui.includes('androidLspApplyWorkspaceEdit(session,action.edit'));
});

test('workspace writes reuse one existing native editbatch endpoint and pass exact source content', () => {
  const body = functionBody('androidLspApplyWorkspaceEdit', 'androidLspExecuteCommand');
  assert.equal(body.split("bcall('/fs/editbatch'").length - 1, 1);
  assert.ok(body.includes('expected_content:item.original'));
  assert.ok(main.includes('"/fs/editbatch" -> localFsEditBatch(body)'));
  assert.ok(main.includes('contentEquals(originalBytes)'));
  assert.ok(main.includes('WorkspaceTransaction.execute(items, workspaceTxIo(), workspaceTxApproval()'));
});

test('existing single-document formatting uses the same UTF-16 edit engine', () => {
  const body = functionBody('androidLspApplyTextEdits', 'androidLspConfirmWorkspaceEdit');
  assert.ok(body.includes('engine.applyTextEdits'));
  assert.ok(!body.includes('ta.value.slice'));
});

test('approval preview lists every changed file and shows bounded diff excerpts', () => {
  const body = functionBody('androidLspApplyWorkspaceEdit', 'androidLspExecuteCommand');
  assert.ok(body.includes("for(const item of changed)lines.push('• '+item.path"));
  assert.ok(body.includes('compactDiff(diffOps(oldLines,newLines),1)'));
  assert.ok(body.includes('Diff preview truncated'));
  assert.ok(!body.includes('changed.slice(0,12)'));
});

test('post-commit LSP document state is updated only after confirmed didChange', () => {
  const body = functionBody('androidLspApplyWorkspaceEdit', 'androidLspExecuteCommand');
  assert.ok(body.includes('let lspSyncFailed=false'));
  assert.ok(body.includes('if(update&&Number.isInteger(update.version))'));
  assert.ok(body.includes('androidLspDocumentSnapshots.set(key,item.content)'));
  assert.ok(body.includes('androidLspDocumentSnapshots.delete(key)'));
  assert.ok(body.includes('androidLspDocumentVersions.delete(key)'));
  assert.ok(body.includes('if(lspSyncFailed)vscodeMktStatus('));
  assert.ok(body.indexOf('if(update&&Number.isInteger(update.version))') < body.indexOf('androidLspDocumentSnapshots.set(key,item.content)'));
});

test('no-op workspace edits count as applied so paired code-action commands can proceed', () => {
  const body = functionBody('androidLspApplyWorkspaceEdit', 'androidLspExecuteCommand');
  assert.ok(body.includes('if(!changed.length)return {applied:true,unchanged:true,files:[]}'));
  const actions = functionBody('androidLspAdvanced', 'androidLspShowDiagnostics');
  assert.ok(actions.includes('if(!applied.applied)'));
  assert.ok(actions.includes('await androidLspExecuteCommand(session,command)'));
  assert.ok(actions.includes('if(applied.synchronized===false)'));
  assert.ok(actions.indexOf('androidLspApplyWorkspaceEdit(session,action.edit') < actions.indexOf('androidLspExecuteCommand(session,command)'));
  assert.ok(ui.includes('return {applied:true,synchronized:!lspSyncFailed,files:changed.map(item=>item.path)}'));
});


test('single resource operations use the dedicated planner, explicit preview and native endpoints', () => {
  const planner = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-lsp-workspace-edits.js'), 'utf8');
  const body = functionBody('androidLspApplyWorkspaceResourceOperation', 'androidLspApplyWorkspaceEdit');
  assert.ok(planner.includes('normalizeWorkspaceResourceOperation'));
  assert.ok(body.includes("bcall('/fs/create'"));
  assert.ok(body.includes("bcall('/fs/rename'"));
  assert.ok(body.includes("bcall('/fs/delete'"));
  assert.ok(body.includes('androidLspConfirmWorkspaceEdit(lines'));
  assert.ok(body.includes("workspace/didCreateFiles"));
  assert.ok(body.includes("workspace/didRenameFiles"));
  assert.ok(body.includes("workspace/didDeleteFiles"));
  assert.ok(body.includes('Close the affected editor tab'));
  assert.ok(!body.includes("bcall('/fs/write'"));
});

test('native create is exclusive, rename never creates destination parents, and delete/rename retain native approval', () => {
  assert.ok(main.includes('"/fs/create" -> localFsCreateExclusive'));
  assert.ok(main.includes('file.createNewFile()'));
  assert.ok(main.includes('requestLocalApproval("Create file"'));
  assert.ok(main.includes('requestLocalApproval("Delete'));
  assert.ok(main.includes('requestLocalApproval("Move or rename"'));
  assert.ok(main.includes('Destination parent folder not found'));
  assert.ok(main.includes('java.nio.file.Files.move(source.toPath(), target.toPath())'));
  assert.ok(main.includes('target.deleteRecursively() else target.delete()'));
  assert.ok(main.includes('removed && !target.exists()'));
  assert.ok(main.includes('ignoreIfNotExists'));
  assert.ok(main.includes('ignoreIfExists'));
  assert.ok(main.includes('WorkspaceTransaction.isGitInternal'));
});

test('Android language-server client advertises supported workspace-edit resource operations without overstating file events', () => {
  assert.ok(host.includes('JSONArray().put("create").put("rename").put("delete")'));
  assert.ok(host.includes('textOnlyTransactional'));
  assert.ok(!host.includes('put("fileOperations"'));
  assert.ok(main.includes('"/lsp/notify" -> AndroidLanguageServerHost.notify'));
  assert.ok(bridge.includes('|lsp\\/[a-z0-9/_-]+|'));
});

test('LSP initialize capabilities match actual Android UI support and UTF-16 indexing', () => {
  assert.ok(host.includes('put("general", JSONObject().put("positionEncodings", JSONArray().put("utf-16")))'));
  assert.ok(host.includes('put("hover", JSONObject().put("contentFormat", JSONArray().put("plaintext")))'));
  assert.ok(host.includes('put("completionItem", JSONObject().put("snippetSupport", false))'));
  assert.ok(!host.includes('documentationFormat'));
  assert.ok(!host.includes('relatedInformation'));
  assert.ok(!host.includes('put("configuration", true)'));
  assert.ok(!host.includes('put("fileOperations"'));
  assert.ok(ui.includes("method==='client/registerCapability'||method==='client/unregisterCapability')error={code:-32601"));
  assert.ok(host.includes('put("window", JSONObject().put("workDoneProgress", true))'));
  assert.ok(ui.includes("method==='window/workDoneProgress/create'"));
  assert.ok(ui.includes("method==='$/progress'"));
  assert.match(ui, /androidLspProgressPruneTimer=setTimeout\([\s\S]{0,180}androidLspProgressRender\(\)/);
  assert.ok(ui.includes("method:'window/workDoneProgress/cancel'"));
  assert.ok(ui.includes('androidLspContentText(item.documentation)'));
  assert.ok(ui.includes('b.title=documentation.slice(0,1200)'));
});

test('timed-out LSP requests are cancelled and late responses are discarded safely', () => {
  assert.ok(main.includes('"/lsp/cancel" -> AndroidLanguageServerHost.cancelRequest'));
  assert.ok(host.includes('fun cancelRequest(id: String, requestId: String)'));
  assert.ok(host.includes('notify(id, "$/cancelRequest", JSONObject().put("id", requestId))'));
  assert.ok(host.includes('session.cancelledRequests.remove(responseId)'));
  assert.match(host, /Keep the tombstone: a write can fail after the peer has received/);
  assert.ok(ui.includes("bcall('/lsp/cancel',{id,requestId})"));
  assert.ok(host.includes('MAX_PENDING_REQUESTS'));
  assert.ok(host.includes('MAX_CANCELLED_REQUESTS'));
});

test('server-created work-done progress is bounded, rendered and cancellable', () => {
  assert.ok(host.includes('put("workDoneProgress", true)'));
  assert.ok(ui.includes('ANDROID_LSP_MAX_PROGRESS_TOKENS=32'));
  assert.ok(ui.includes("method==='window/workDoneProgress/create'"));
  assert.ok(ui.includes("method==='$/progress'"));
  assert.match(ui, /androidLspProgressPruneTimer=setTimeout\([\s\S]{0,180}androidLspProgressRender\(\)/);
  assert.ok(ui.includes("method:'window/workDoneProgress/cancel'"));
  assert.ok(ui.includes('androidLspProgressTokens.delete(sessionId)'));
  assert.ok(ui.includes("value.kind==='begin'"));
  assert.ok(ui.includes("value.kind==='report'"));
  assert.ok(ui.includes("value.kind==='end'"));
});

test('partial-results module and workspace-edit planner load before the LSP client; release metadata matches v51.21', () => {
  assert.ok(manifest.core.indexOf('05-markdown-diff.js') < manifest.core.indexOf('24-vscode-marketplace.js'), 'diff helpers load before the LSP approval preview');
  assert.ok(manifest.core.indexOf('24-lsp-workspace-edits.js') < manifest.core.indexOf('24-vscode-marketplace.js'));
  assert.ok(manifest.core.indexOf('24-lsp-partial-results.js') < manifest.core.indexOf('24-vscode-marketplace.js'));
  assert.ok(gradle.includes('versionCode 31891'));
  assert.ok(gradle.includes("3.19.1-android-v51.21"));
});
