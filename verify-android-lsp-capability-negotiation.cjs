'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const host = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8');
const ui = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['LSP client explicitly negotiates UTF-16 positions used by Kotlin/JVM and JavaScript strings', /\.put\("general", JSONObject\(\)\.put\("positionEncodings", JSONArray\(\)\.put\("utf-16"\)\)\)/.test(host)],
  ['hover advertises plaintext only because the Android panel uses text rendering', /\.put\("hover", JSONObject\(\)\.put\("contentFormat", JSONArray\(\)\.put\("plaintext"\)\)\)/.test(host) && !/contentFormat.*markdown/.test(host)],
  ['completion does not claim snippet support or rich documentation rendering', /snippetSupport", false/.test(host) && !/documentationFormat/.test(host)],
  ['LSP completion documentation is exposed only as a bounded plaintext tooltip', /androidLspContentText\(item\.documentation\)/.test(ui) && /b\.title=documentation\.slice\(0,1200\)/.test(ui)],
  ['diagnostics do not advertise related-information rendering that the panel does not provide', !/publishDiagnostics", JSONObject\(\)\.put\("relatedInformation"/.test(host)],
  ['workspace configuration and generic client file-operation events are not advertised without their full UI support', !/put\("configuration", true\)/.test(host) && !/put\("fileOperations"/.test(host)],
  ['supported workspace apply-edit and workspace-folder handlers remain advertised', /put\("applyEdit", true\)/.test(host) && /put\("workspaceFolders", true\)/.test(host) && /workspace\/applyEdit/.test(ui) && /workspace\/workspaceFolders/.test(ui)],
  ['supported WorkspaceEdit resource operations remain advertised with text-only transactional semantics', /put\("documentChanges", true\)/.test(host) && /put\("resourceOperations", JSONArray\(\)\.put\("create"\)\.put\("rename"\)\.put\("delete"\)\)/.test(host) && /textOnlyTransactional/.test(host)],
  ['dynamic registration remains disabled in static text-document synchronization capabilities', /put\("synchronization", JSONObject\(\)\.put\("dynamicRegistration", false\)/.test(host)],
  ['unsupported dynamic registration is answered with MethodNotFound instead of a false success', /method==='client\/registerCapability'\|\|method==='client\/unregisterCapability'\)error=\{code:-32601/.test(ui) && /Dynamic capability registration is disabled by this client/.test(ui)],
  ['work-done progress is advertised only with a registered-token UI and server create handler', /put\("window", JSONObject\(\)\.put\("workDoneProgress", true\)\)/.test(host) && /method==='window\/workDoneProgress\/create'/.test(ui) && /androidLspProgressMap\(session.id,true\)/.test(ui) && /method==='\$\/progress'/.test(ui)],
  ['workspace configuration compatibility fallback preserves one empty result per item without advertising configuration support', /method==='workspace\/configuration'[\s\S]{0,180}items\.map\(item=>item&&typeof item\.section==='string'\?\{\}:\{\}\)/.test(ui) && !/put\("configuration", true\)/.test(host)],
  ['release metadata is advanced to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [label, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${label}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} LSP capability-negotiation checks passed`);
process.exitCode = failed ? 1 : 0;
