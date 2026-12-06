'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { loadFragments, ROOT } = require('./helpers/load.cjs');

const api = loadFragments(
  ['01-core-helpers-state.js', '14-sessions.js'],
  ['mergeFirebaseHistorySnapshot', 'firebaseHistorySessionIsValid', 'window']
);
const appRoot = path.join(ROOT, '..');
const activity = fs.readFileSync(path.join(appRoot, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const firestoreRules = fs.readFileSync(path.join(appRoot, 'firebase/firestore.pairing.rules'), 'utf8');
const storageRules = fs.readFileSync(path.join(appRoot, 'firebase/storage.chat-history.rules'), 'utf8');
const sessionSource = fs.readFileSync(path.join(ROOT, 'src-js/14-sessions.js'), 'utf8');

const session = (id, updated, messages) => ({ id, title: id, updated, messages: messages.map(content => ({ role: 'user', content })) });

test('Firebase history module is exposed to the Android native bridge', () => {
  assert.ok(api.window.CodeSpaceFirebaseHistory);
  assert.equal(typeof api.window.CodeSpaceFirebaseHistory.exportSnapshot, 'function');
  assert.equal(typeof api.window.CodeSpaceFirebaseHistory.importSnapshot, 'function');
});

test('restore imports missing sessions without deleting local sessions', () => {
  const local = [session('local1', 100, ['local'])];
  const remote = { schemaVersion: 1, activeSessionId: 'remote1', sessions: [session('remote1', 200, ['cloud'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'local1', remote);
  assert.deepEqual(Array.from(result.sessions, s => s.id).sort(), ['local1', 'remote1']);
  assert.equal(result.importedCount, 1);
  assert.equal(result.curId, 'local1', 'a non-empty local active chat stays selected');
});

test('newer remote session replaces an older local copy with the same id', () => {
  const local = [session('same', 100, ['old'])];
  const remote = { schemaVersion: 1, sessions: [session('same', 200, ['new'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'same', remote);
  assert.equal(result.sessions[0].messages[0].content, 'new');
  assert.equal(result.mergedCount, 1);
  assert.equal(result.importedCount, 0);
});

test('newer local session is never overwritten by an older cloud snapshot', () => {
  const local = [session('same', 300, ['local-new'])];
  const remote = { schemaVersion: 1, sessions: [session('same', 200, ['cloud-old'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'same', remote);
  assert.equal(result.sessions[0].messages[0].content, 'local-new');
  assert.equal(result.mergedCount, 0);
});

test('equal timestamps prefer the copy with more messages', () => {
  const local = [session('same', 300, ['one'])];
  const remote = { schemaVersion: 1, sessions: [session('same', 300, ['one', 'two'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'same', remote);
  assert.equal(result.sessions[0].messages.length, 2);
  assert.equal(result.mergedCount, 1);
});

test('restore skips malformed session records but preserves valid ones', () => {
  const local = [session('local', 1, ['keep'])];
  const remote = { schemaVersion: 1, sessions: [
    { id: '../bad', title: 'bad', updated: 4, messages: [] },
    session('good', 5, ['ok'])
  ] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'local', remote);
  assert.equal(result.skippedCount, 1);
  assert.ok(result.sessions.some(s => s.id === 'good'));
  assert.ok(result.sessions.some(s => s.id === 'local'));
});

test('restore skips a conversation containing malformed message records', () => {
  const local = [session('local', 1, ['keep'])];
  const remote = { schemaVersion: 1, sessions: [session('valid', 3, ['cloud']), { id: 'broken', updated: 2, messages: [null] }] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'local', remote);
  assert.equal(result.skippedCount, 1);
  assert.ok(result.sessions.some(s => s.id === 'local'));
  assert.ok(result.sessions.some(s => s.id === 'valid'));
  assert.ok(!result.sessions.some(s => s.id === 'broken'));
});

test('a restore never drops a legacy local session because its message shape is incomplete', () => {
  const local = [{ id: 'legacy', title: 'Legacy', updated: 1, messages: [null] }];
  const remote = { schemaVersion: 1, sessions: [session('cloud', 2, ['ok'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'legacy', remote);
  assert.ok(result.sessions.some(s => s.id === 'legacy'));
  assert.ok(result.sessions.some(s => s.id === 'cloud'));
});

test('matching local inline image attachments survive a newer cloud session merge', () => {
  const local = [{ ...session('same', 100, ['same text']), messages: [{ role: 'user', content: 'same text', image: 'local-image-data' }] }];
  const remote = { schemaVersion: 1, sessions: [session('same', 200, ['same text'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'same', remote);
  assert.equal(result.sessions[0].messages[0].image, 'local-image-data');
});

test('active cloud chat is selected when the local current chat is empty', () => {
  const local = [session('blank', 1, [])];
  const remote = { schemaVersion: 1, activeSessionId: 'cloud-active', sessions: [session('cloud-active', 10, ['restored'])] };
  const result = api.mergeFirebaseHistorySnapshot(local, 'blank', remote);
  assert.equal(result.curId, 'cloud-active');
});

test('Android native bridge implements Firebase Storage backup and restore operations', () => {
  for (const token of [
    'firebaseBackupChatHistory', 'firebaseHistoryImportComplete', 'confirmFirebaseHistoryRestore',
    'FirebaseStorage.getInstance()', '.putFile(Uri.fromFile(localFile)', '.getFile(Uri.fromFile(tempFile))',
    'GZIPOutputStream', 'GZIPInputStream', 'MessageDigest.getInstance("SHA-256")',
    'firebaseHistoryMaxBytes', 'firebaseHistoryMaxCompressedBytes'
  ]) assert.ok(activity.includes(token), `Missing Android Firebase history behavior: ${token}`);
  assert.ok(activity.includes('@JavascriptInterface fun firebaseBackupChatHistory(payload: String) {'));
  assert.ok(activity.includes('try { executor.execute { uploadFirebaseHistorySnapshot(payload) } }'));
  assert.match(activity, /setPositiveButton\(\"Merge history\"\)/);
});

test('Android history restore restricts the Storage object to the signed-in UID and verifies size and checksum', () => {
  assert.match(activity, /val requiredPrefix = "users\/\$uid\/chat-history\/snapshots\//);
  assert.match(activity, /expectedHash\.matches\(Regex\("\[a-f0-9\]\{64\}"\)\)/);
  assert.match(activity, /The Firebase history checksum did not match/);
  assert.match(activity, /total > firebaseHistoryMaxBytes/);
});

test('Firestore rules isolate the current history pointer by Firebase UID and validate bounded metadata', () => {
  assert.match(firestoreRules, /match \/users\/\{uid\}\/chatHistory\/\{historyId\}/);
  assert.match(firestoreRules, /allow get, list: if signedOwner\(uid\)/);
  assert.match(firestoreRules, /historyId == 'current'/);
  assert.match(firestoreRules, /compressedBytes <= 10 \* 1024 \* 1024/);
  assert.match(firestoreRules, /uncompressedBytes <= 12 \* 1024 \* 1024/);
});

test('Storage rules require same UID, gzip content, checksum metadata and size limit', () => {
  assert.match(storageRules, /request\.auth\.uid == uid/);
  assert.match(storageRules, /request\.resource\.contentType == 'application\/gzip'/);
  assert.match(storageRules, /request\.resource\.size <= 10 \* 1024 \* 1024/);
  assert.match(storageRules, /request\.resource\.metadata\.sha256\.matches/);
});

test('backup waits for full IndexedDB hydration instead of exporting the capped localStorage copy', () => {
  assert.match(sessionSource, /if \(idbHydrationPromise\) await idbHydrationPromise/);
  assert.match(sessionSource, /if \(!idbHydrationSucceeded\)[\s\S]*?Backup was stopped/);
  assert.match(sessionSource, /if \(idbBooted\) await persistSessionsIDB\(\)/);
  assert.match(fs.readFileSync(path.join(appRoot, 'codespace-core-3.18.4/src-js/01-core-helpers-state.js'), 'utf8'), /idbHydrationSucceeded = true/);
  assert.doesNotMatch(sessionSource, /localStorage\.getItem\('agent3\.sessions'\)/);
});

test('Firebase history automatically restores on WebView readiness and initializes cloud only when no backup exists', () => {
  assert.match(activity, /startFirebaseHistoryAutoSync\(\)/);
  assert.match(activity, /if \(doc\.exists\(\)\) restoreFirebaseChatHistory\(autoMode = true\)[\s\S]*?else beginFirebaseHistoryBackup\(silent = true\)/);
  assert.match(activity, /override fun onPageFinished\(view: WebView, url: String\?\)[\s\S]*?appWebReady = true[\s\S]*?startFirebaseHistoryAutoSync\(\)/);
  assert.match(activity, /override fun onResume\(\)[\s\S]*?startFirebaseHistoryAutoSync\(\)/);
});

test('automatic chat changes are debounced and use pull-merge-push rather than blind cloud overwrite', () => {
  assert.match(sessionSource, /function queueFirebaseHistoryAutoBackup\(\)/);
  assert.match(sessionSource, /\}, 3000\)/);
  assert.match(sessionSource, /enableAutoBackup\(\) \{ firebaseHistoryAutoBackupEnabled = true; \}/);
  assert.match(fs.readFileSync(path.join(appRoot, 'codespace-core-3.18.4/src-js/01-core-helpers-state.js'), 'utf8'), /queueFirebaseHistoryAutoBackup\(\)/);
  assert.match(activity, /firebaseAutoBackupChatHistory\(payload: String\)/);
  assert.match(activity, /performFirebaseHistoryAutoSync\(payload\)/);
  assert.match(activity, /restoreFirebaseChatHistory\(autoMode = true, operationAlreadyBusy = true\)/);
  assert.match(activity, /firebaseHistoryPendingAutoPayload/);
});

test('Firebase Connect no longer exposes manual history backup or restore menu actions', () => {
  const dialog = activity.slice(activity.indexOf('private fun showFirebaseConnectDialog()'), activity.indexOf('/** Google ID token'));
  assert.match(dialog, /automatic restore and backup are enabled/i);
  assert.match(dialog, /arrayOf\("Pair with Desktop", "Paired devices", "Sign out"\)/);
  assert.doesNotMatch(dialog, /"Backup chat history to Firebase"|"Restore chat history from Firebase"/);
});
