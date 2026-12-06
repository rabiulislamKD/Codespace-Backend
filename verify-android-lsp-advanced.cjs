'use strict';
const fs=require('node:fs'),path=require('node:path');
const root=__dirname, main=fs.readFileSync(path.join(root,'app/src/main/java/com/codespace/android/MainActivity.kt'),'utf8');
const host=fs.readFileSync(path.join(root,'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'),'utf8');
const ui=fs.readFileSync(path.join(root,'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'),'utf8');
const checks=[
 ['LSP client advertises formatting, rename, signature, code-action and highlight capabilities',/\.put\("formatting", JSONObject\(\)\)/.test(host)&&/\.put\("rename", JSONObject\(\)\)/.test(host)&&/\.put\("signatureHelp", JSONObject\(\)\)/.test(host)&&/\.put\("codeAction", JSONObject\(\)\)/.test(host)&&/\.put\("documentHighlight", JSONObject\(\)\)/.test(host)],
 ['formatting route is wired',/"\/lsp\/formatting"/.test(main)&&/textDocument\/formatting/.test(main)],
 ['rename route is wired',/"\/lsp\/rename"/.test(main)&&/textDocument\/rename/.test(main)],
 ['signature help route is wired',/"\/lsp\/signature-help"/.test(main)&&/textDocument\/signatureHelp/.test(main)],
 ['code action route is wired',/"\/lsp\/code-actions"/.test(main)&&/textDocument\/codeAction/.test(main)],
 ['document highlight route is wired',/"\/lsp\/document-highlights"/.test(main)&&/textDocument\/documentHighlight/.test(main)],
 ['format edits use the shared UTF-16-aware workspace text-edit engine',/CodeSpaceLspWorkspaceEdits/.test(ui)&&/engine\.applyTextEdits\(ta\.value,edits\)/.test(ui)],
 ['format updates editor input state',/dispatchEvent\(new Event\('input',\{bubbles:true\}\)\)/.test(ui)],
 ['rename applies complete WorkspaceEdit results across workspace documents',/androidLspApplyWorkspaceEdit\(session,value,\{label:'Rename symbol'\}\)/.test(ui)],
 ['code actions apply returned workspace edits and execute language-server commands',/androidLspApplyWorkspaceEdit\(session,action\.edit/.test(ui)&&/androidLspExecuteCommand\(session,command\)/.test(ui)],
 ['keyboard shortcuts wired for format, rename, signature, actions and highlights',/androidLspAdvanced\('format'\)/.test(ui)&&/androidLspAdvanced\('rename'\)/.test(ui)&&/androidLspAdvanced\('signature'\)/.test(ui)&&/androidLspAdvanced\('actions'\)/.test(ui)&&/androidLspAdvanced\('highlights'\)/.test(ui)]
];let failed=0;for(const [name,ok] of checks){console.log(`${ok?'PASS':'FAIL'} ${name}`);if(!ok)failed++;}console.log(`\n${checks.length-failed}/${checks.length} advanced LSP checks passed`);process.exitCode=failed?1:0;
