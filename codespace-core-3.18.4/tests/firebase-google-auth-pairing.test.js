const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..', '..');
const activity = fs.readFileSync(path.join(root, 'app/src/main/java/com/codespace/android/MainActivity.kt'), 'utf8');
const gradle = fs.readFileSync(path.join(root, 'app/build.gradle'), 'utf8');
const rules = fs.readFileSync(path.join(root, 'firebase/firestore.pairing.rules'), 'utf8');
const protocol = fs.readFileSync(path.join(root, 'FIREBASE-DESKTOP-PAIRING-PROTOCOL.md'), 'utf8');
const config = JSON.parse(fs.readFileSync(path.join(root, 'app/google-services.json'), 'utf8'));

test('Android Google sign-in uses Credential Manager and exchanges Google ID token with Firebase Auth', () => {
  assert.ok(gradle.includes("androidx.credentials:credentials:1.3.0"));
  assert.ok(gradle.includes("androidx.credentials:credentials-play-services-auth:1.3.0"));
  assert.ok(gradle.includes("com.google.android.libraries.identity.googleid:googleid:1.1.1"));
  assert.ok(activity.includes('CredentialManager.create(this)'));
  assert.ok(activity.includes('GetGoogleIdOption.Builder()'));
  assert.ok(activity.includes('getString(R.string.default_web_client_id)'));
  assert.ok(activity.includes('GoogleAuthProvider.getCredential(idToken, null)'));
  assert.ok(activity.includes('signInWithCredential(firebaseCredential)'));
});

test('Android pairing creates short-lived owner-scoped requests and waits for explicit Desktop approval', () => {
  assert.ok(activity.includes('collection("pairingRequests").document(requestId)'));
  assert.ok(activity.includes('"status" to "pending"'));
  assert.ok(activity.includes('Timestamp(Date(now + 10 * 60 * 1000L))'));
  assert.ok(activity.includes('"approved" -> finalizeFirebasePairing'));
  assert.ok(activity.includes('"status" to "active"'));
  assert.ok(activity.includes('listenToFirebaseDevice(uid, deviceId)'));
});

test('Android can observe device revocation and list/revoke account-owned device records', () => {
  assert.ok(activity.includes('state == "revoked"'));
  assert.ok(activity.includes('showFirebasePairedDevicesDialog'));
  assert.ok(activity.includes('chosen.reference.delete()'));
});

test('Firestore rules scope pairing and device records to the authenticated Firebase UID', () => {
  assert.ok(rules.includes('request.auth.uid == uid'));
  assert.ok(rules.includes("request.resource.data.status == 'pending'"));
  assert.ok(rules.includes("request.resource.data.status == 'approved'"));
  assert.ok(rules.includes('resource.data.expiresAt > request.time'));
  assert.ok(rules.includes("request.resource.data.status == 'paired'"));
  assert.ok(rules.includes("request.resource.data.status in ['active', 'revoked']"));
  assert.ok(rules.includes("get(/databases/$(database)/documents/users/$(uid)/pairingRequests/$(request.resource.data.pairRequestId)).data.status == 'approved'"));
  assert.ok(!rules.includes('allow read, write: if true'));
});

test('Desktop integration contract documents the exact Android pairing paths and approval transitions', () => {
  assert.ok(protocol.includes('users/{uid}/pairingRequests/{requestId}'));
  assert.ok(protocol.includes('users/{uid}/devices/{deviceId}'));
  assert.ok(protocol.includes("status: 'approved'"));
  assert.ok(protocol.includes("status == 'pending'"));
});

test('Firebase configuration matches the CodeSpace Android application and includes a web OAuth client', () => {
  assert.equal(config.project_info.project_id, 'codespace-d9c7a');
  assert.equal(config.client[0].client_info.android_client_info.package_name, 'com.codespace.android');
  assert.ok(config.client[0].oauth_client.some(client => client.client_type === 3));
});
