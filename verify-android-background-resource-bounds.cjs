#!/usr/bin/env node
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = (name) => fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android', name), 'utf8');
const checks = [];
function check(name, condition) {
  checks.push({ name, ok: !!condition });
}
const lsp = read('AndroidLanguageServerHost.kt');
check('LSP reader pool has a bounded queue', /ArrayBlockingQueue<Runnable>\(8\)/.test(lsp));
check('LSP reader pool caps at eight workers', /8,\s*8,\s*30L/.test(lsp));
check('LSP start cleans up rejected reader submissions', /RejectedExecutionException[\s\S]*?sessions\.remove\(id, session\)[\s\S]*?process\.destroy/.test(lsp));
const uwb = read('UWBMessageHandler.kt');
check('SAF watcher count is capped', /maxWatchers\s*=\s*4/.test(uwb));
check('SAF watcher executor queue is bounded', /ArrayBlockingQueue<Runnable>\(4\)/.test(uwb));
check('SAF watcher shutdown stops and clears watchers', /fun shutdown\(\)[\s\S]*?watchers\.values\.forEach \{ it\.stop\(\) \}[\s\S]*?watchers\.clear\(\)[\s\S]*?executor\.shutdownNow\(\)/.test(uwb));
const ws = read('UWBWebSocketServer.kt');
check('UWB request executor queue is bounded', /ArrayBlockingQueue<Runnable>\(64\)/.test(ws));
check('UWB request overload returns retry response', /RejectedExecutionException[\s\S]*?Bridge is busy; retry this request/.test(ws));
const failures = checks.filter(x => !x.ok);
for (const item of checks) console.log(`${item.ok ? 'PASS' : 'FAIL'} ${item.name}`);
console.log(`\n${checks.length - failures.length}/${checks.length} checks passed`);
if (failures.length) process.exit(1);
