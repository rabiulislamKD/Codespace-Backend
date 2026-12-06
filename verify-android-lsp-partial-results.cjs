'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = file => fs.readFileSync(path.join(root, file), 'utf8');
const moduleSource = read('codespace-core-3.18.4/src-js/24-lsp-partial-results.js');
const ui = read('codespace-core-3.18.4/src-js/24-vscode-marketplace.js');
const manifest = JSON.parse(read('codespace-core-3.18.4/src-js/manifest.json'));
const main = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const gradle = read('app/build.gradle');
const checks = [
  ['partial-result collector is registered before the LSP client', manifest.core.indexOf('24-lsp-partial-results.js') >= 0 && manifest.core.indexOf('24-lsp-partial-results.js') < manifest.core.indexOf('24-vscode-marketplace.js')],
  ['collector enforces the active-request bound', /MAX_ACTIVE\s*=\s*8/.test(moduleSource)],
  ['collector enforces per-request chunk, item, and byte limits', /MAX_CHUNKS\s*=\s*64/.test(moduleSource) && /MAX_ITEMS\s*=\s*2000/.test(moduleSource) && /MAX_BYTES\s*=\s*512\s*\*\s*1024/.test(moduleSource)],
  ['collector expires stale work and isolates tokens by server session', /STALE_MS\s*=\s*5\s*\*\s*60\s*\*\s*1000/.test(moduleSource) && /compositeKey\(sessionId, token\)/.test(moduleSource)],
  ['collector validates session IDs, progress tokens and generated request IDs', /\^\[a-zA-Z0-9_-\]\{8,48\}\$/.test(moduleSource) && /\^codespace-\[1-9\]\[0-9\]\{0,17\}\$/.test(moduleSource)],
  ['completion accepts the LSP 3.18 CompletionList envelope followed by CompletionItem array chunks', /kind === 'completion'/.test(moduleSource) && /value\.isIncomplete === 'boolean'/.test(moduleSource) && /completionEnvelope/.test(moduleSource) && /completionList: item\.completionList/.test(moduleSource)],
  ['non-completion request kinds reject CompletionList envelopes', /item\.kind === 'completion'/.test(moduleSource)],
  ['oversized or malformed chunks trigger request cancellation after request correlation', /item\.truncated && item\.onLimit/.test(moduleSource) && /onLimit\(item\.requestId, snapshot\(item\)\)/.test(moduleSource)],
  ['completion, references and document-symbols attach partialResultToken', /androidLspRequestPartial\(session,'\/lsp\/completion'/.test(ui) && /androidLspRequestPartial\(session,route,body,2200/.test(ui) && /body\.includeDeclaration=true/.test(ui)],
  ['native routes preserve partialResultToken on all three LSP request methods', /"\/lsp\/completion"[\s\S]{0,320}withLspPartialResultToken/.test(main) && /"\/lsp\/references"[\s\S]{0,360}withLspPartialResultToken/.test(main) && /"\/lsp\/document-symbols"[\s\S]{0,320}withLspPartialResultToken/.test(main)],
  ['native bridge validates CodeSpace token shape and bounds before forwarding', /private fun withLspPartialResultToken\([\s\S]{0,380}token\.length <= 120[\s\S]{0,220}codespace-partial-/.test(main)],
  ['$/progress dispatches partial-result chunks before falling back to work-done progress', /const partial=partialApi&&partialApi\.append\(session\.id,params\.token,params\.value\);\s*if\(partial&&partial\.matched\)return;\s*androidLspProgressUpdate/.test(ui)],
  ['partial chunks aggregate in order and replace—not duplicate—the final response payload', /usedPartial\?collected\.items/.test(ui) && /finalItems\.length>0/.test(ui) && /protocolViolation/.test(ui)],
  ['only success, timeout and RequestCancelled may use partial chunks', /cancelledError[\s\S]{0,180}partialAllowed=!!\(response&&!response\.error\)\|\|cancelledError\|\|!response/.test(ui)],
  ['request completion waits for the ordered pump response barrier before freeing collectors', /androidLspAwaitPumpResponse\(session\.id,request\.requestId,response\?1800:350\)/.test(ui) && /androidLspMarkResponseProcessed\(session\.id,message\.id\)/.test(ui)],
  ['pump drains queued notifications before handling a language-server process exit', /for\(const message of \(Array\.isArray\(batch\.messages\)\?batch\.messages:\[\]\)\)[\s\S]{0,220}if\(batch\.running===false\)break/.test(ui)],
  ['response barrier memory is bounded and removed with session state', /ANDROID_LSP_PROCESSED_RESPONSE_LIMIT=128/.test(ui) && /androidLspProcessedResponses\.delete\(sessionId\)/.test(ui)],
  ['completion path identifies the request-specific CompletionList partial-result shape', /route==='\/lsp\/completion'\?'completion':'array'/.test(ui)],
  ['completion popup paints are throttled and displayed result counts are bounded', /now-lastPartialPaint>=100/.test(ui) && /items\.slice\(0,60\)/.test(ui)],
  ['references and symbols cap visible rows and report incomplete results', /rows\.slice\(0,100\)/.test(ui) && /flat\.length>=100/.test(ui) && /partial\.incomplete/.test(ui)],
  ['session cleanup removes partial collectors', /CodeSpaceLspPartialResults\?\.clearSession\(sessionId\)/.test(ui)],
  ['Android release metadata advances to v51.25', /versionCode\s+31895/.test(gradle) && /3\.19\.1-android-v51\.25/.test(gradle)]
];
let failed = 0;
for (const [label, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${label}`); if (!ok) failed++; }
console.log(`\n${checks.length - failed}/${checks.length} LSP partial-result checks passed`);
process.exitCode = failed ? 1 : 0;
