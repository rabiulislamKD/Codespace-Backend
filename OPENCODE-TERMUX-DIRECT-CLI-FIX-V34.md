# OpenCode Termux direct CLI routing fix — v34

## User-verified baseline
Both commands return `OK` with `reason: "stop"` in Termux, both from `$HOME` and from `/storage/emulated/0/Website`:

- `opencode run --format json --model opencode/hy4-flash-free -- "Reply with exactly OK"`
- `opencode run --format json --model opencode/big-pickle -- "Reply with exactly OK"`

This confirms the selected models, JSON `run` mode, and tested workspace directory work in the user's Termux environment.

## Root cause found in v33 routing
The Android regular-chat runner (`runOpenCodeAndroidLocal`) attempted `runOpenCodeAntiGemNative` before calling the native `/opencode/run` command. The AntiGem path starts a separate bridge process which starts its own `opencode serve`, sets a generated `OPENCODE_CONFIG`, and sends prompts through the server HTTP API. Therefore, ordinary CodeSpace chat was not guaranteed to execute the exact Termux `opencode run --format json` command that the user had tested.

## v34 change
- Regular Android OpenCode chat now goes directly through `runOpenCodeAndroidLocalOnce` → `/opencode/run` → Termux `bash -lc` → the installed Termux OpenCode executable.
- The exact selected `provider/model` ID continues to be passed as `--model`.
- Existing CLI JSONL parsing, run-handle polling, cancellation, session continuation, and provider-error handling are retained.
- An explicit diagnostic event records `route: termux-opencode-run-direct`.
- The AntiGem bridge and Phase 12 functions remain in the source for specialized flows that explicitly invoke them; they no longer preempt ordinary Android OpenCode chat.
- Canonical JS, Android JS asset, and generated Android `app.js` bundle are synchronized.

## Verification limits
Host-side regression and source checks validate routing and packaging. They do not compile the Android APK or execute a live provider request on the user's phone. The HTTP 429 is not claimed fixed until CodeSpace is tested on-device with the same two models.
