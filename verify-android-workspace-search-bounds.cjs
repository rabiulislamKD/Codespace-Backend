#!/usr/bin/env node
'use strict';
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const api = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/UWBFileOperations.kt'), 'utf8');
const engine = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/WorkspaceContentSearch.kt'), 'utf8');
const adapter = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/SafWorkspaceSearchNode.kt'), 'utf8');
const checks = [
  ['SAF API delegates to the executable search engine', /WorkspaceContentSearch\.search\(/.test(api)],
  ['search has a hard 1..200 result limit', /optInt\("maxResults", 60\)\.coerceIn\(1, 200\)/.test(api) && /maxResults in 1\.\.200/.test(engine)],
  ['search caps file scans at 300', /maxFilesScanned: Int = 300/.test(engine)],
  ['search caps directory scans at 500', /maxDirectoriesScanned: Int = 500/.test(engine)],
  ['search caps visited entries at 3000', /maxEntriesVisited: Int = 3000/.test(engine)],
  ['search caps recursion depth at 20', /maxDepth: Int = 20/.test(engine)],
  ['per-file bytes are bounded by actual stream reads', /readBounded\(stream, minOf\(options\.maxFileBytes, remainingBytes\)\)/.test(engine)],
  ['aggregate bytes use actual bytes read, not metadata lengths', /bytesScanned \+= read\.bytes\.size\.toLong\(\)/.test(engine) && !/child\.length\(\)/.test(engine)],
  ['chunked reads never exceed the remaining budget', /input\.read\(buffer, 0, remaining\)/.test(engine)],
  ['incomplete reads and partial stream failures are marked truncated', /if \(read\.hitLimit \|\| read\.failed\) truncated = true/.test(engine) && /failed = true/.test(engine)],
  ['unreadable files and directories report partial results', /if \(stream == null\) \{\s*truncated = true/.test(engine) && /catch \(_:\s*Exception\) \{\s*truncated = true/.test(engine)],
  ['hidden and dependency/build/VCS directories are excluded', /"\.git", "node_modules", "\.gradle", "\.agent", "build", "dist", "target", "\.next"/.test(engine) && /name\.startsWith\("\."\)/.test(engine)],
  ['binary files are skipped unless explicitly included', /binaryExtensions\.any/.test(engine) && /bytes\.any \{ it == 0\.toByte\(\) \}/.test(engine)],
  ['SAF adapter streams child rows through a cursor, handles null directory MIME types and opens document streams lazily', /override fun visitChildren\(/.test(adapter) && /contentResolver\.query\(childrenUri/.test(adapter) && /openInputStream\(documentUri\)/.test(adapter) && /if \(document\.isDirectory\) DocumentsContract/.test(adapter) && /!mimeType\.isNullOrEmpty\(\)/.test(adapter)],
  ['response exposes bytes and traversal diagnostics', /put\("bytesScanned", result\.bytesScanned\)/.test(api) && /put\("directoriesScanned", result\.directoriesScanned\)/.test(api) && /put\("entriesVisited", result\.entriesVisited\)/.test(api)]
];
let failed = 0;
for (const [name, ok] of checks) {
  console.log(`${ok ? 'PASS' : 'FAIL'} ${name}`);
  if (!ok) failed++;
}
console.log(`\n${checks.length - failed}/${checks.length} workspace-search source checks passed`);
process.exitCode = failed ? 1 : 0;
