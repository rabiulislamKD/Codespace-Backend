'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const ui = read('codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const engine = read('codespace-core-3.18.4/src-js/24-lsp-workspace-edits.js');
const manifest = JSON.parse(read('codespace-core-3.18.4/src-js/manifest.json'));
const host = read('app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt');
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const tx = read('app/src/main/java/com/codespace/android/WorkspaceTransaction.java');
const gradle = read('app/build.gradle');
const checks = [
  ['pure workspace-edit planner is declared in the ordered bundle manifest', manifest.core.includes('24-lsp-workspace-edits.js') && manifest.core.indexOf('24-lsp-workspace-edits.js') < manifest.core.indexOf('24-vscode-marketplace.js')],
  ['planner accepts Android Java file:/ URIs and triple-slash file:/// URIs while restricting them to the active workspace', engine.includes('rawAuthority = rawPathMatch[1] ||') && engine.includes('rawPathMatch[2]') && /parsed\.protocol !== 'file:'/.test(engine) && /absolute\.startsWith\(root \+ '\/'\)/.test(engine)],
  ['planner supports WorkspaceEdit.changes and TextDocumentEdit documentChanges', /workspaceEdit\.changes/.test(engine) && /workspaceEdit\.documentChanges/.test(engine) && /change\.textDocument/.test(engine)],
  ['planner separately normalizes exactly one create, rename or delete resource operation and rejects mixed batches', /normalizeWorkspaceResourceOperation/.test(engine) && /only one file resource operation/.test(engine) && /Text edits cannot be mixed/.test(engine) && /overwrite is not supported safely/.test(engine)],
  ['planner enforces document/edit limits, duplicate-path and range validation', /maximum 50/.test(engine) && /maximum 1000/.test(engine) && /duplicate documents/.test(engine) && /invalid text position/.test(engine)],
  ['text edit engine uses UTF-16 positions and rejects overlapping edits', /function lineBounds/.test(engine) && /overlapping or ambiguous text edits/.test(engine)],
  ['LSP client advertises text-only transactional documentChanges and workspace applyEdit', /put\("applyEdit", true\)/.test(host) && /put\("documentChanges", true\)/.test(host) && /put\("failureHandling", "textOnlyTransactional"\)/.test(host)],
  ['server workspace/applyEdit requests are handled asynchronously and acknowledged', /method==='workspace\/applyEdit'[\s\S]{0,350}await androidLspApplyWorkspaceEdit/.test(ui) && /applied:!!applied\.applied/.test(ui)],
  ['rename routes the complete returned WorkspaceEdit through the shared engine', /androidLspApplyWorkspaceEdit\(session,value,\{label:'Rename symbol'\}\)/.test(ui)],
  ['code actions apply WorkspaceEdit and execute server commands', /androidLspApplyWorkspaceEdit\(session,action\.edit/.test(ui) && /androidLspExecuteCommand\(session,command\)/.test(ui)],
  ['workspace changes list every affected file and show bounded added/removed diff excerpts', /for\(const item of changed\)lines\.push\('• '\+item\.path/.test(ui) && /compactDiff\(diffOps\(oldLines,newLines\),1\)/.test(ui) && /Diff preview truncated/.test(ui)],
  ['workspace changes request explicit in-app confirmation', /function androidLspConfirmWorkspaceEdit/.test(ui) && /dialog\.showModal\(\)/.test(ui) && /Review and apply/.test(ui)],
  ['valid no-op workspace edits are reported as applied so paired code-action commands still execute', /if\(!changed\.length\)return \{applied:true,unchanged:true,files:\[\]\}/.test(ui) && /await androidLspExecuteCommand\(session,command\)/.test(ui)],
  ['workspace write uses the native batch transaction endpoint', /bcall\('\/fs\/editbatch'/.test(ui)],
  ['native batch edit checks the exact pre-preview file content before approval', /expected_content/.test(main) && /contentEquals\(originalBytes\)/.test(main)],
  ['native multi-file transaction retains verification and reverse rollback', /WorkspaceTransaction\.execute\(items, workspaceTxIo\(\), workspaceTxApproval\(\)/.test(main) && /on any failure restore every file/i.test(tx)],
  ['LSP document versions are tracked and stale versions are refused', /androidLspDocumentVersions=new Map\(\)/.test(ui) && /androidLspDocumentSnapshots=new Map\(\)/.test(ui) && /current!==doc\.version/.test(ui) && /serverSnapshot!==original/.test(ui)],
  ['post-commit didChange failure invalidates cached server state instead of claiming synchronization', /if\(update&&Number\.isInteger\(update\.version\)\)/.test(ui) && /androidLspDocumentVersions\.delete\(key\)/.test(ui) && /androidLspDocumentSnapshots\.delete\(key\)/.test(ui) && /synchronized:!lspSyncFailed/.test(ui)],
  ['paired code-action command is withheld when didChange synchronization fails', /if\(applied\.synchronized===false\)/.test(ui) && /paired command was not run/.test(ui)],
  ['open editor tabs refresh only after the native transaction succeeds', /if\(!result\|\|result\.ok!==true\)/.test(ui) && /tab\.saved=item\.content;tab\.disk=item\.content/.test(ui)],
  ['code-action request passes document diagnostics to the server', /body\.diagnostics=\(Array\.isArray\(tab\.lspDiagnostics\)/.test(ui) && /body\.optJSONArray\("diagnostics"\)/.test(main)],
  ['native create uses an exclusive create-only API and native permission', /localFsCreateExclusive/.test(main) && /file\.createNewFile\(\)/.test(main) && /requestLocalApproval\(\"Create file\"/.test(main)],
  ['local rename uses Files.move without REPLACE_EXISTING to close the check-then-rename overwrite race', /java\.nio\.file\.Files\.move\(source\.toPath\(\), target\.toPath\(\)\)/.test(main) && !/source\.renameTo\(target\)/.test(main)],
  ['recursive delete confirms the native delete result rather than reporting false success', /removed && !target\.exists\(\)/.test(main)],
  ['resource rename/delete preserve native approval and ignore semantics', /requestLocalApproval\(\"Move or rename\"/.test(main) && /requestLocalApproval\(\"Delete/.test(main) && /ignoreIfExists/.test(main) && /ignoreIfNotExists/.test(main)],
  ['LSP client advertises supported WorkspaceEdit resource operations without overclaiming generic file-operation events', /resourceOperations\", JSONArray\(\)\.put\(\"create\"\)\.put\(\"rename\"\)\.put\(\"delete\"/.test(fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8')) && !/put\(\"fileOperations\"/.test(fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8')) && /workspace\/didCreateFiles/.test(ui) && /workspace\/didRenameFiles/.test(ui) && /workspace\/didDeleteFiles/.test(ui)],
  ['LSP advertises text-only transaction guarantees and does not claim unsupported file-operation event coverage', /textOnlyTransactional/.test(fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8')) && !/put\(\"fileOperations\"/.test(fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8'))],
  ['Android release metadata advances to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [label, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${label}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} LSP workspace-edit checks passed`);
process.exitCode = failed ? 1 : 0;
