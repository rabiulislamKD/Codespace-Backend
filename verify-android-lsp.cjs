'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const host = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8');
const editor = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'), 'utf8');
const checks = [
  ['Android LSP process/protocol host exists', fs.existsSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'))],
  ['process start endpoint requires approval', /requestLocalApproval\("Start language server/.test(main) && /requestLocalApproval\("Start \$language language server/.test(main)],
  ['configured auto-start reads bounded workspace config', /\.codespace-tools\/lsp\.json/.test(main) && /configFile\.length\(\) <= 32_000L/.test(main)],
  ['tool executable confined to canonical .codespace-tools/bin', /File\(cwd, "\.codespace-tools\/bin"\)\.canonicalFile/.test(host) && /binary\.path\.startsWith\(tools\.path \+ File\.separator\)/.test(host)],
  ['LSP launches direct native executables or the bundled Node runner without a shell', /ProcessBuilder\(command\)/.test(host) && /libcodespace-node-runner\.so/.test(host) && !/ProcessBuilder\("sh"/.test(host)],
  ['stdout is isolated for protocol and stderr is separately captured', /redirectErrorStream\(false\)/.test(host) && /readProtocol\(session\)/.test(host) && /readStderr\(session\)/.test(host)],
  ['incoming Content-Length headers are parsed', /private fun readFrame\(input: InputStream\)/.test(host) && /Content-Length/.test(host) && /read\(body, offset, size - offset\)/.test(host)],
  ['incoming and outgoing frame sizes bounded', /MAX_MESSAGE = 256 \* 1024/.test(host) && /size in 1\.\.MAX_MESSAGE/.test(host) && /payload\.size in 1\.\.MAX_MESSAGE/.test(host)],
  ['header and notification queue bounds', /MAX_HEADER = 8192/.test(host) && /MAX_QUEUED_MESSAGES = 200/.test(host) && /MAX_QUEUE_BYTES = 1_000_000/.test(host)],
  ['JSON-RPC response correlation', /responses: ConcurrentHashMap<String, JSONObject>/.test(host) && /fun response\(/.test(host) && /responses\[responseId\]/.test(host)],
  ['incoming server notifications are queued', /inbound: ArrayDeque<JSONObject>/.test(host) && /fun read\(/.test(host)],
  ['diagnostics notifications cached per document URI', /textDocument\/publishDiagnostics/.test(host) && /diagnostics\[uri\]/.test(host)],
  ['initialize and initialized handshake endpoints wired', /"\/lsp\/initialize" -> AndroidLanguageServerHost\.initialize/.test(main) && /"\/lsp\/initialized" -> AndroidLanguageServerHost\.initialized/.test(main)],
  ['document open/change/save/close lifecycle wired', ['open','change','save','close'].every(x => main.includes(`"/lsp/document/${x}"`))],
  ['completion, hover, definition and references requests wired', ['completion','hover','definition','references'].every(x => main.includes(`"/lsp/${x}"`))],
  ['editor sends document changes to configured native servers', /androidLspSync\(event,tab\)/.test(editor) && /\/lsp\/document\/open/.test(editor) && /\/lsp\/document\/change/.test(editor)],
  ['editor displays LSP completions and supports F12 definition', /vscodeRequestEditorCompletions/.test(editor) && /csExtCompletionPopup/.test(editor) && /e\.key!=='F12'/.test(editor) && /\/lsp\/definition/.test(editor)],
  ['editor wires hover, references and document-symbol actions', /androidLspRequestFeature\('hover'\)/.test(editor) && /androidLspRequestFeature\('references'\)/.test(editor) && /androidLspRequestFeature\('symbols'\)/.test(editor) && /e\.altKey&&e\.key==='F1'/.test(editor) && /e\.shiftKey&&e\.key==='F12'/.test(editor)],
  ['editor opens per-document diagnostic details', /androidLspShowDiagnostics/.test(editor) && /csAndroidLspPanel/.test(editor) && /\/lsp\/diagnostics/.test(editor)],
  ['document-symbol and diagnostics endpoints are routed', /\/lsp\/document-symbols/.test(main) && /\/lsp\/diagnostics/.test(main)],
  ['explicit Local/SAF execution restriction remains', /Language servers currently require the app-private Local workspace/.test(main)],
  ['session count and argument bounds retained', /MAX_SESSIONS = 4/.test(host) && /args\.size <= 32/.test(host)],
  ['process shutdown and forced termination fallback', /process\.destroy\(\)/.test(host) && /destroyForcibly\(\)/.test(host)],
  ['bundled language-server availability not falsely advertised', /languageServerExecutablesBundled", false/.test(main)],
  ['Node-based LSP uses a workspace-contained JS entrypoint and packaged Android runner', /executable\.trim\(\) == \"node\"/.test(host) && /nodeRunner/.test(host) && /entrypointFile/.test(host)],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} Android LSP source checks passed`);
process.exitCode = failed ? 1 : 0;
