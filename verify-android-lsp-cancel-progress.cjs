'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const host = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/AndroidLanguageServerHost.kt'), 'utf8');
const main = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const ui = fs.readFileSync(path.join(root, 'codespace-core-3.18.4/src-js/24-vscode-marketplace.js'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const checks = [
  ['request IDs are registered before the request can be written and answered', /s\.pendingRequests\.add\(requestId\)[\s\S]{0,280}val result = send\(id/.test(host)],
  ['pending plus uncollected responses are bounded at 100', /pendingRequests\.size \+ s\.responses\.size < MAX_PENDING_REQUESTS/.test(host)],
  ['cancel API validates only CodeSpace-generated request IDs', /fun cancelRequest\(id: String, requestId: String\)[\s\S]{0,180}\^codespace-\[1-9\]\[0-9\]\{0,17\}\$/.test(host)],
  ['cancellation is sent through the standard LSP $/cancelRequest notification', /notify\(id, "\$\/cancelRequest", JSONObject\(\)\.put\("id", requestId\)\)/.test(host)],
  ['cancelled request tombstones are time- and count-bounded', /MAX_CANCELLED_REQUESTS = 100/.test(host) && /CANCELLED_REQUEST_TTL_MS/.test(host) && /cancelledRequests\.entries\.toList\(\)/.test(host)],
  ['late cancelled responses are discarded from the response map', /cancelledRequests\.remove\(responseId\) == null[\s\S]{0,420}responses\[responseId\] = JSONObject/.test(host)],
  ['response completion racing cancellation is returned to the waiting client', /completed != null[\s\S]{0,180}put\("completed", true\)[\s\S]{0,100}put\("response", completed\)/.test(host)],
  ['native /lsp/cancel route is connected', /"\/lsp\/cancel" -> AndroidLanguageServerHost\.cancelRequest/.test(main)],
  ['UI timeout sends cancellation and handles a response that completed during the race', /bcall\('\/lsp\/cancel',\{id,requestId\}\)/.test(ui) && /cancelled\.completed&&cancelled\.response/.test(ui)],
  ['client advertises workDoneProgress only with an actual progress UI', /put\("window", JSONObject\(\)\.put\("workDoneProgress", true\)\)/.test(host) && /csAndroidLspProgress/.test(ui)],
  ['server progress creation validates tokens and caps them at 32 per session', /ANDROID_LSP_MAX_PROGRESS_TOKENS=32/.test(ui) && /existingProgress&&existingProgress\.size>=ANDROID_LSP_MAX_PROGRESS_TOKENS/.test(ui) && /Work-done progress token must be a bounded string/.test(ui)],
  ['$/progress notifications dispatch to partial-result collection and work-done progress UI', /method==='\$\/progress'[\s\S]{0,160}partialApi\.append/.test(ui) && /androidLspProgressUpdate\(session,params\)/.test(ui) && /value\.kind==='begin'/.test(ui) && /value\.kind==='report'/.test(ui) && /value\.kind==='end'/.test(ui)],
  ['progress labels and messages use textContent rather than HTML injection', /title\.textContent=String\(item\.title/.test(ui) && /detail\.textContent=item\.message/.test(ui)],
  ['cancellable work progress sends the LSP window/workDoneProgress/cancel notification', /method:'window\/workDoneProgress\/cancel'/.test(ui) && /params:\{token:item\.token\}/.test(ui)],
  ['progress state is removed when its language-server session ends', /androidLspProgressTokens\.delete\(sessionId\)/.test(ui)],
  ['stale progress UI expires even if the server sends no further updates', /androidLspProgressPruneTimer=setTimeout\([\s\S]{0,180}androidLspProgressRender\(\)/.test(ui)],
  ['cancellation tombstone is retained when the notification write fails', /catch \(error: Exception\) \{\s*\/\/ Keep the tombstone/.test(host)],
  ['Android release metadata is advanced to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} LSP cancellation/progress checks passed`);
process.exitCode = failed ? 1 : 0;
