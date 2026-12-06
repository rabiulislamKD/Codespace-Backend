# AntiGem OpenCode bridge — upstream provenance

* Project: https://github.com/Santoshkurmi/antigem
* Pinned commit: `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`
* Relevant upstream path: `agy_ide_bridge/`
* Upstream tarball SHA-256: `a7b4ad8baf6b7f31d271e6f83c9e7dab7e5873a7b42155ad665936d63f349985`
* License: GNU General Public License v3.0 (full text in `LICENSE`).

This directory contains the complete corresponding source for the bundled
`libcodespace_opencode_bridge.so`, plus the upstream Android OpenCode client
sources used as the API contract reference.

## Modifications made for this integration

1. `agy_ide_bridge/pkg/buildinfo/version.json` is copied from the repository root `version.json`
   at build time, exactly as the upstream Gradle build does. No Go source was altered.
2. The build script (`scripts/build-antigem-opencode-android.sh`) patches the *local Go toolchain*
   so `syscall.Faccessat` uses legacy `faccessat` instead of `faccessat2`; Android's seccomp
   filter rejects `faccessat2`. This affects the build host only, not the bridge source or API.
3. CodeSpace adds an Android-side supervisor/client and WebView routing under
   `codespace-integration/` in the GPL archive. The bridge is started with
   `--bind 127.0.0.1 --port 18764 --no-hub --no-claude --no-codex`, so it owns one
   `opencode serve` process and is never exposed outside the device.

No upstream route, schema, authentication header, event name or response format was invented.
The API contract was taken from the pinned upstream files in `upstream-android-client/opencode/`.

## Reproduce

```sh
./scripts/build-antigem-opencode-android.sh
sha256sum app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so
# expected: 1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014
```
