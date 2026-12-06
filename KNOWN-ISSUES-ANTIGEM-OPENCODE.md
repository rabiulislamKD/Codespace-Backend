# Known issues / limitations — v47.7 AntiGem OpenCode integration

1. **Stage 1 archive was absent.** The documented Stage 1 ZIP and named files
   were not found on the device. The Stage 1-equivalent files were reconstructed
   from the verified original archive and pinned upstream source; they are not
   byte-identical to a missing original Stage 1 artifact.

2. **No live device verification.** Startup, staging, permission, SSE,
   cancellation and reconnect paths are implemented and statically tested but
   have not been exercised on a physical device with a logged-in OpenCode
   account. The first run may need additional on-device tuning.

3. **Free quota exhausted.** Live AI turns are blocked by OpenCode HTTP 429 /
   `provider.free-limit`. Paid-account model behavior remains untested.

4. **First bridge start is slow.** The 14 MB Go binary is copied privately into
   Termux as bounded base64 chunks to avoid public storage; roughly 150
   `RUN_COMMAND` calls are used. Subsequent starts reuse the staged binary.

5. **Go toolchain workaround.** Android seccomp rejects `faccessat2`, which Go
   1.26 calls during tool lookup. The reproducible build script patches the
   local Go toolchain to use legacy `faccessat`. This is a build-host change;
   the pinned upstream Go source is unmodified.

6. **Tool-result transcript rendering.** Live tool events update the activity
   feed; the final chat answer is rendered from OpenCode's persisted assistant
   text. A full per-tool transcript row layout was not added because the UI
   must remain unchanged.

7. **Old PAT.** A plaintext GitHub token previously pasted in chat is
   compromised and must be rotated. It is not stored in this project or used
   by the build.
