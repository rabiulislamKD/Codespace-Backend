'use strict';
const fs = require('node:fs');
const p = 'app/src/main/java/com/codespace/android/MainActivity.kt';
const s = fs.readFileSync(p, 'utf8');
const checks = [
  ['Android Local reports browser bridge connected', /"\/bridge\/status"\s*->\s*JSONObject\(\)\.put\("connected", true\)/.test(s)],
  ['browser tool dispatcher route is wired', /"\/bridge\/call"\s*->\s*localBrowserBridgeCall\(body\)/.test(s)],
  ['browser action allowlist is bounded', /action in setOf\("open", "back", "forward", "reload", "read", "tabs", "screenshot", "click", "type", "scroll", "eval", "wait", "console", "network", "upload", "dom_snapshot", "a11y_tree", "cdp_enable".*?"cdp_disconnect".*?"press_key".*?"download"\)/s.test(s)],
  ['browser open allows HTTPS and HTTP localhost only', /Android browser agent opens HTTPS sites and HTTP localhost only/.test(s)],
  ['browser read returns text, links, dimensions and interactive elements', /"read"\s*->\s*\{.*?scrollY:window\.scrollY.*?links:.*?elements:/s.test(s)],
  ['browser click supports CSS selectors and viewport coordinates', /document\.elementFromPoint\(\$\{x\.coerceIn/.test(s) && /A CSS selector or viewport coordinates are required/.test(s) && /document\.querySelector\(\$\{JSONObject\.quote\(selector\)\}\)/.test(s)],
  ['browser type supports controlled input setter and optional submit', /Object\.getOwnPropertyDescriptor\(p,'value'\)/.test(s) && /args\.optBoolean\("submit",false\)/.test(s)],
  ['browser wait is time bounded', /timeoutMs",5000\)\.coerceIn\(250,15000\)/.test(s)],
  ['browser screenshot is bounded and encoded as image data URI', /bytes\.size\s*<=\s*2_000_000/.test(s) && /data:image\/jpeg;base64,/.test(s)],
  ['arbitrary page JavaScript is explicitly permission gated', fs.readFileSync('codespace-core-3.18.4/src-js/09-browser-bridge.js','utf8').includes("approve('Run JavaScript in your Chrome tab?'")],
  ['browser evaluation has a bounded script size and timeout', /code.length<=16_000/.test(s) && /browserEvaluate\(.*?12000\)/s.test(s)],
  ['no JavaScript interface is added to external browser tabs', /addJavascriptInterface\(NativeAgentBridge\(\), "CodeSpaceNative"\)/.test(s) && !/addJavascriptInterface/.test(s.slice(s.indexOf('private fun newWebView'), s.indexOf('private fun buildShell')))],
];
let failed = 0;
for (const [name, ok] of checks) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`
${checks.length - failed}/${checks.length} Android browser-agent checks passed`);
process.exitCode = failed ? 1 : 0;
