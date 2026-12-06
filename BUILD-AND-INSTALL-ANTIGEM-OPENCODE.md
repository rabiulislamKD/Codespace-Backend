# Build and install — CodeSpace v47.7 + AntiGem OpenCode bridge

## Prerequisites

* Android ARM64 device with Termux installed.
* OpenCode CLI installed in Termux at `/data/data/com.termux/files/usr/bin/opencode`.
* Termux storage setup: run `termux-setup-storage` once in Termux.
* On-device Gradle 8.9 and the existing Android SDK/NDK used by the v47.7 build.

## Build

```sh
cd CodeSpace-v47.7-AntiGem-OpenCode

# 1. Rebuild/verify the pinned Go bridge (optional; binary is already bundled).
./scripts/build-antigem-opencode-android.sh

# 2. Regenerate the WebView bundle after any JS change.
node build-android-web-bundle.cjs

# 3. Build the APK and GPL archive.
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle \
  assembleDebug buildAntiGemOpenCodeGplArchive --no-daemon --offline

# 4. Run all JS tests.
cd codespace-core-3.18.4 && node --test tests/*.test.js
```

Expected bridge SHA-256:
`1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`.

## Install / use

1. Install `app/build/outputs/apk/debug/app-debug.apk`.
2. Open CodeSpace, select a workspace folder, and choose an OpenCode model.
3. On the first OpenCode message, CodeSpace checks the loopback bridge. If it is
   not healthy, it stages the packaged binary privately into Termux and starts
   it with `--bind 127.0.0.1 --port 18764`. Grant `RUN_COMMAND` if prompted.
4. The bridge starts/reuses the single OpenCode server and the chat uses real
   session/prompt/SSE/permission/interrupt calls. If startup fails, the
   untouched CLI route (`/opencode/run`) is used automatically.
5. The single composer button keeps its existing Send/Queue/Stop behavior.

Bridge logs: `/data/data/com.termux/files/home/.codespace/bridge.log`.
Bridge PID: `/data/data/com.termux/files/home/.codespace/pid`.

No network port is exposed beyond loopback. The bridge token is generated with
`SecureRandom`, persisted in CodeSpace private preferences, and sent only in the
dynamic `x-ag<token>_9qx` request header.
