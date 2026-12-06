# CodeSpace Desktop ↔ Android Firebase pairing protocol

**Firebase project:** `codespace-d9c7a`  
**Android package:** `com.codespace.android`  
**Identity:** Firebase Authentication Google provider; both apps must resolve to the same Firebase Auth UID.

This contract matches the Android implementation in `MainActivity.kt`. The Desktop app source was not included in the supplied Android archive, so the Desktop UI and listener are specified here but have not been added to Desktop.

## Firestore paths

- Pending Android request: `users/{uid}/pairingRequests/{requestId}`
- Paired device registry: `users/{uid}/devices/{deviceId}`

The Android app creates a request containing:

| Field | Meaning |
|---|---|
| `uid` | Firebase Authentication UID |
| `requestId` | Random 32-character request id |
| `pairCode` | Random 8-character visual confirmation code |
| `deviceId` | Persistent random Android installation id |
| `deviceName` | Android manufacturer/model label |
| `platform` | `android` |
| `appVersion` | Installed CodeSpace version |
| `status` | Initially `pending` |
| `createdAt` | Firestore server timestamp |
| `expiresAt` | Timestamp approximately 10 minutes after creation |

## Required Desktop behavior

1. Use the existing Desktop Google sign-in flow. Read `auth.currentUser.uid`; do not create a separate identity system.
2. In **File → Firebase Connect**, query `users/{uid}/pairingRequests` where `status == 'pending'`.
3. Display device name, app version, pair code, and expiration. Do not silently approve requests.
4. After the user explicitly approves and confirms the displayed code, update only these fields on that request: `status: 'approved'`, `approvedAt: serverTimestamp()`, and `approvedByDeviceId: <this Desktop installation id>`.
5. To reject, set `status: 'rejected'` and `rejectedAt: serverTimestamp()`.
6. Listen to `users/{uid}/devices` for active devices. Android creates its device document only after observing `approved`; it then changes the request status to `paired`.
7. For revocation, set the device document's `status` to `revoked` (or delete it). Android listens for this and updates its local paired state.
8. Revoke expired pending requests instead of approving them. The Android app also checks `expiresAt` before completing the pair.

Example Desktop approval (Firebase Web SDK):

```js
import { collection, onSnapshot, query, where, doc, updateDoc, serverTimestamp } from 'firebase/firestore';

const uid = auth.currentUser?.uid;
if (!uid) throw new Error('Sign in with Google first');
const requests = collection(db, 'users', uid, 'pairingRequests');
const pending = query(requests, where('status', '==', 'pending'));
const stop = onSnapshot(pending, snapshot => {
  // Render pending requests and require an explicit user approval action.
});

async function approveAndroidRequest(requestId, displayedCode, requestData, desktopDeviceId) {
  if (requestData.pairCode !== displayedCode) throw new Error('Pair code mismatch');
  if (!requestData.expiresAt || requestData.expiresAt.toMillis() <= Date.now()) {
    throw new Error('Pairing request expired');
  }
  await updateDoc(doc(db, 'users', uid, 'pairingRequests', requestId), {
    status: 'approved',
    approvedAt: serverTimestamp(),
    approvedByDeviceId: desktopDeviceId
  });
}
```

The code is a human confirmation value, not a substitute for authentication. Access is restricted by Firestore rules to the same Firebase UID. Because both clients use the same UID, another client already signed in as that same account can technically update that user’s pairing records too; the Desktop approval is an explicit user-consent step, not cryptographic attestation that the request came from a particular Desktop binary. Strong device attestation would require a trusted server-side approval flow. Do not put service-account credentials in either client.

## Firestore rules

`firebase/firestore.pairing.rules` contains a scoped rules template for these two subcollections. Review and merge it with your existing rules; do not replace other application rules blindly. Firestore rules that match the same request are OR-combined, so remove any broad overlapping allow rule that would bypass these owner checks.

## Console prerequisites

- Enable **Authentication → Sign-in method → Google**.
- Register the Android signing certificate SHA-1 (and SHA-256) in Firebase Project settings for `com.codespace.android`, then download the updated `google-services.json`.
- Create/enable the Cloud Firestore database and deploy the reviewed rules.
- The Android Credential Manager implementation uses the Web OAuth client id generated as `default_web_client_id` from `google-services.json`.

## Not yet implemented in this Android-only package

- Desktop-side File menu UI, pending-request listener, and approval action.
- Workspace file synchronization and terminal streaming. Pairing only creates a trusted account-scoped device relationship; it does not share files by itself.
