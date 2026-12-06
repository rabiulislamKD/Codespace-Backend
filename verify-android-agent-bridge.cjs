#!/usr/bin/env node
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = p => fs.readFileSync(path.join(root, p), 'utf8');
const activity = read('app/src/main/java/com/codespace/android/MainActivity.kt');
const cdp = read('app/src/main/java/com/codespace/android/AndroidWebViewCdp.kt');
const app = read('app/src/main/assets/codespace-web/js/app.js');
const tests = [
  ['Android local API is exposed only through the bundled IDE WebView', activity.includes('addJavascriptInterface(NativeAgentBridge(), "CodeSpaceNative")') && activity.includes('fun localApiCall(pathname: String, bodyJson: String)')],
  ['Android Local bridge is seeded without a loopback server or external token', activity.includes('codespace-native://local') && activity.includes('android-local-native')],
  ['Local API routes browser calls into the native WebView agent', activity.includes('"/bridge/call" -> localBrowserBridgeCall(body)')],
  ['Browser agent supports inspect, read, click, type and scroll', activity.includes('"read" -> {') && activity.includes('"click" -> {') && activity.includes('"type" -> {') && activity.includes('"scroll" -> {')],
  ['Browser agent supports key events, hover, select and wait', activity.includes('"press_key" -> {') && activity.includes('"hover" -> {') && activity.includes('"select" -> {') && activity.includes('"wait" -> {')],
  ['Browser agent captures console output in page reads and JS execution results', activity.includes('page.put("console", browserDiagnostics') && activity.includes('result.put("console", browserDiagnostics')],
  ['Browser agent has bounded JavaScript evaluation and selector lengths', activity.includes('code.length<=16_000') && activity.includes('selector.length<=1000')],
  ['Android page JavaScript awaits promises and async function bodies', activity.includes('async function(){') && activity.includes('value=await') && activity.includes('window.__codespaceAsyncRuns')],
  ['Async page execution has bounded timeout and navigation-loss reporting', activity.includes('timeout_ms') && activity.includes('coerceIn(1_000, 60_000)') && activity.includes('Page context was replaced or navigated')],
  ['Browser JS tool advertises async/await and configurable timeout', app.includes('On Android, supports async/await, promises') && app.includes("timeout_ms: { type: 'integer'")],
  ['Browser diagnostics collect WebView console messages', activity.includes('override fun onConsoleMessage(message: ConsoleMessage)') && activity.includes('browserConsoleEvents.add(row)')],
  ['DevTools Protocol uses an app-local abstract socket and WebSocket session', cdp.includes('Namespace.ABSTRACT') && cdp.includes('Sec-WebSocket-Key') && cdp.includes('fun command(')],
  ['Browser DevTools activation and arbitrary CDP commands require user approval', app.includes('Enable Chrome DevTools Protocol for this Android browser?') && app.includes('Send Chrome DevTools Protocol command?')],
  ['Android Local browser DevTools has native network, console, accessibility and upload paths', activity.includes('browserDiagnosticsOnWorker(args: JSONObject)') && activity.includes('a11y_tree') && activity.includes('private fun browserUpload(args: JSONObject)') && cdp.includes('fun connect(')],
  ['Android Browser Agent routes extra browser actions through the native bridge', app.includes("bridgeRun('press_key'") && app.includes("bridgeRun('hover'") && app.includes("bridgeRun('select'") && app.includes("bridgeRun('wait'") && app.includes("bridgeRun('download'")],
  ['External website WebView is not granted the privileged IDE bridge', activity.includes('addJavascriptInterface(NativeAgentBridge(), "CodeSpaceNative")') && !/browserWebView[\s\S]{0,500}addJavascriptInterface\(NativeAgentBridge/.test(activity)],
  ['File writes, terminal commands and deletion use native approval checks', activity.includes('requestLocalApproval("Run Android shell command"') && activity.includes('requestLocalApproval("Delete') && activity.includes('requestLocalApproval("Write file"')],
  ['Agent tool descriptions expose browser console, network, JS and DOM controls', app.includes("name: 'browser_run_js'") && app.includes("name: 'browser_console'") && app.includes("name: 'browser_network'") && app.includes("name: 'browser_dom_snapshot'")],
  ['Browser scroll tool can target nested scroll containers', app.includes('Optional CSS selector for a nested scrollable element') && activity.includes('val selector=args.optString("selector", "")')]
];
let failed = 0;
for (const [name, ok] of tests) { console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`); if (!ok) failed++; }
console.log(`\n${tests.length - failed}/${tests.length} Android Agent Bridge checks passed`);
if (failed) process.exit(1);
