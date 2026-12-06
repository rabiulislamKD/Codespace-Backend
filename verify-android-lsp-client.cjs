'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const source = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'), 'utf8');
const checks = [
  ['LSP client maintains a dedicated server-message pump per session', /androidLspPumps=new Map\(\)/.test(source) && /function androidLspStartPump\(session\)/.test(source)],
  ['pump reads bounded batches through the native LSP queue', /bcall\('\/lsp\/read',\{id:session\.id,limit:80,waitMs:500\}\)/.test(source)],
  ['pump drains queued messages before stopping when native process reports stopped', /for\(const message of \(Array\.isArray\(batch\.messages\)\?batch\.messages:\[\]\)\)/.test(source) && /if\(batch\.running===false\)break/.test(source)],
  ['pump retries transient bridge errors with a bounded retry count', /if\(\+\+failures>=3\)break/.test(source)],
  ['server request replies use JSON-RPC 2.0 and preserve original IDs', /jsonrpc:'2\.0',id/.test(source) && /androidLspSendServerReply\(session\.id,message\.id/.test(source)],
  ['workspace configuration requests receive a response for each requested item', /method==='workspace\/configuration'[\s\S]{0,180}items\.map/.test(source)],
  ['workspace folders requests receive a Local workspace URI', /method==='workspace\/workspaceFolders'[\s\S]{0,120}androidLspWorkspaceFolder/.test(source) && /file:\/\/\//.test(source)],
  ['dynamic capability registration requests are rejected because dynamic registration is disabled', /method==='client\/registerCapability'\|\|method==='client\/unregisterCapability'/.test(source) && /Dynamic capability registration is disabled by this client/.test(source)],
  ['work-done progress create and $/progress notifications reach the bounded progress UI', /method==='window\/workDoneProgress\/create'/.test(source) && /method==='\$\/progress'/.test(source) && /androidLspProgressRender\(\)/.test(source)],
  ['unsupported execute-command requests are rejected without executing commands', /workspace\/executeCommand'[\s\S]{0,140}code:-32601/.test(source)],
  ['workspace edits use preview, version checks and the native transactional batch writer', /androidLspApplyWorkspaceEdit/.test(source) && /androidLspConfirmWorkspaceEdit/.test(source) && /fs\/editbatch/.test(source)],
  ['unknown server requests receive JSON-RPC method-not-found errors', /code:-32601,message:'Client request is not supported: '\+method/.test(source)],
  ['publishDiagnostics notifications update active editor diagnostics', /textDocument\/publishDiagnostics'[\s\S]{0,500}tab\.lspDiagnostics=diagnostics/.test(source)],
  ['server log and show-message notifications are surfaced in editor status', /window\/logMessage'\|\|method==='window\/showMessage/.test(source)],
  ['pump starts only after successful initialize and initialized notification', /await bcall\('\/lsp\/initialized',\{id:session\.id\}\);return true/.test(source) && /androidLspStartPump\(session\)/.test(source)],
  ['failed initialization clears state and stops the failed process', /androidLspInit\.delete\(session\.id\);await bcall\('\/lsp\/stop',\{id:session\.id\}\)/.test(source)],
  ['the LSP pump is not duplicated for an already-pumped session', /if\(androidLspPumps\.has\(session\.id\)\)return/.test(source)],
  ['pump cleanup removes only its own active control token', /androidLspPumps\.get\(session\.id\)===control\)androidLspPumps\.delete/.test(source)]
];
let failed=0;
for(const [name,ok] of checks){console.log(`${ok?'PASS':'FAIL'} ${name}`);if(!ok)failed++;}
console.log(`\n${checks.length-failed}/${checks.length} Android LSP client lifecycle checks passed`);
process.exitCode=failed?1:0;
