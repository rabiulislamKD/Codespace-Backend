const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const androidRoot = path.join(root, '..', 'app');
const menu = fs.readFileSync(path.join(root, 'src-js', '22-menubar.js'), 'utf8');
const bundle = fs.readFileSync(path.join(androidRoot, 'src', 'main', 'assets', 'codespace-web', 'js', 'app.js'), 'utf8');
const activity = fs.readFileSync(path.join(androidRoot, 'src', 'main', 'java', 'com', 'codespace', 'android', 'MainActivity.kt'), 'utf8');
const appGradle = fs.readFileSync(path.join(androidRoot, 'build.gradle'), 'utf8');
const rootGradle = fs.readFileSync(path.join(root, '..', 'build.gradle'), 'utf8');
const config = JSON.parse(fs.readFileSync(path.join(androidRoot, 'google-services.json'), 'utf8'));

test('Firebase Connect is in the File menu and only enabled in Android native host', () => {
  assert.ok(menu.includes("['File', ["));
  assert.ok(menu.includes('Firebase Connect'));
  assert.ok(menu.includes('CodeSpaceNative.firebaseConnect'));
  assert.ok(menu.includes('on: () => !!(window.CodeSpaceNative'));
  assert.ok(bundle.includes('Firebase Connect'));
});

test('Android native bridge exposes Firebase Connect dialog', () => {
  assert.ok(activity.includes('@JavascriptInterface fun firebaseConnect()'));
  assert.ok(activity.includes('private fun showFirebaseConnectDialog()'));
  assert.ok(activity.includes('firebase_enabled'));
  assert.ok(activity.includes('FirebaseApp.getInstance()'));
});

test('Firebase Android config package matches the installed CodeSpace application', () => {
  assert.equal(config.client[0].client_info.android_client_info.package_name, 'com.codespace.android');
  assert.equal(config.project_info.project_id, 'codespace-d9c7a');
});

test('Gradle applies Google Services and includes the requested Firebase SDKs', () => {
  assert.ok(rootGradle.includes('com.google.gms.google-services'));
  assert.ok(appGradle.includes("id 'com.google.gms.google-services'"));
  for (const sdk of ['firebase-auth', 'firebase-firestore', 'firebase-storage', 'firebase-messaging', 'firebase-analytics']) {
    assert.ok(appGradle.includes(sdk), `Missing ${sdk}`);
  }
});
