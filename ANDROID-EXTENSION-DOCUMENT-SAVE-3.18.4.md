# CodeSpace Android 3.18.4 — Extension TextDocument Save

## Change

The Node.js VS Code-compatible extension host now persists dirty editor documents through the existing workspace filesystem RPC when an extension calls `TextDocument.save()`.

- `TextDocument.isDirty` is now stateful.
- Editor document synchronization marks changed documents dirty.
- `TextDocument.save()` writes UTF-8 contents through `workspace.writeFile`, clears the dirty flag only after the write succeeds, and emits `workspace.onDidSaveTextDocument`.
- `workspace.applyEdit()` marks the document clean after its write has succeeded.
- Native workspace permission checks remain in the existing RPC handler; failed writes leave the document dirty.

## Verification

- `node --check codespace-core-3.18.4/vscode-node-extension-host.cjs` — passed.
- `node verify-android-extension-host.cjs` — 12/12 passed.
- `node codespace-core-3.18.4/verify-vscode-node-host.cjs` — 58/58 passed.
- `node --test tests/*.test.js` from `codespace-core-3.18.4/` — 127/127 passed, including two new document-save regression tests.

These are source/host-side tests. They do not establish Android APK build or device-runtime success.
