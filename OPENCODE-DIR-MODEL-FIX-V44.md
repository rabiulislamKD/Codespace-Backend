# CodeSpace v44 — OpenCode `--dir` fix + selected-model display fix

Supersedes the v43 deliverable. Android 14 / arm64-v8a, Termux (F-Droid), OpenCode CLI v2.x.

## 1. The `--dir` error

Device error was: `Unrecognized flag: --dir in command opencode run`.

Verified against the real binary (`opencode v2.0.32-android-termux.1`):

```
LD_LIBRARY_PATH=/data/data/com.termux/files/usr/lib OPENCODE_DISABLE_FFF=1 ./opencode2.bin run --help
```

`opencode run` supports `--standalone`, `--server`, `--continue/-c`, `--session/-s`,
`--fork`, `--model/-m`, `--agent`, `--format (default|json)`, `--file/-f`, `--title`,
`--thinking`, `--auto`. There is **no `--dir`** flag. The workspace is supplied as the
process working directory instead.

## 2. Files / functions changed

### Desktop core (`codespace-core-3.18.4`)

| File | Function / location | Change |
|---|---|---|
| `agent-server.js` | `openCodeRun()` (~line 798) | Removed `'--dir', ROOT` from argv; `spawn` keeps `cwd: ROOT` |
| `src-js/07-meters-approvals.js` | `syncModelBtn()` | Added OpenCode-mode branch so the chatbox shows the selected OpenCode model |
| `verify.cjs` | lines 55, 76, 225, 268 | Updated stale assertions (`--dir` absent; `fullPrompt`; abort re-check) |
| `tests/helpers/composer-dom.cjs` | harness | Exposes `activeOpenCodeModel`, `syncModelBtn`, `modelLabel`, native payloads |
| `tests/termux-execution-v39.test.js` | Termux argv test | `--dir` check scoped to the command line; asserts `cd ${shQuote(workDir)}` |
| `tests/opencode-cli-no-dir-flag-v43.test.js` | new | 9 execution-level regression tests |
| `tests/opencode-model-display-v43.test.js` | new | 6 regression tests for the selected-model display |

### Android app (local build only — not in the GitHub repo)

| File | Function | Change |
|---|---|---|
| `app/src/main/java/com/codespace/android/MainActivity.kt` | `shQuote()` (new), `openCodeRun` command builder | POSIX single-quote escaping; `cd <workspace> &&` before the CLI |
| `app/build.gradle` | version | `versionCode 31847`, `versionName '3.19.1-android-v44'` |

## 3. Before / after arguments

**Desktop `agent-server.js`**

```
before:  [ ...prefix, 'run', '--format', 'json', '--dir', ROOT ]
after :  [ ...prefix, 'run', '--format', 'json' ]        // spawn cwd: ROOT
```

**Android `MainActivity.kt` (`openCodeRun`)**

```
before:  OPENCODE_CONFIG=... '.../opencode' run --format json <model> <session> <auto> -- <prompt>
after :  cd '<workDir>' && OPENCODE_CONFIG=<quoted> '<opencode>' run --format json <model> <session> <auto> -- <quoted prompt>
```

`shQuote(value)` = `"'" + value.replace("'", "'\\''") + "'"` (POSIX-safe; replaces the old
`JSONObject.quote()` which left `$`/backticks live inside double quotes).

Kept unchanged: `run`, `--format json`, `--model`, `--session`, `--auto`, prompt handling,
streaming, cancellation, session continuation, model selection, error reporting.

## 4. Test results

- `node --test tests/*.test.js` → **183 pass / 0 fail** (168 prior + 9 `--dir` + 6 model-display).
- `verify-android-folder-bridge.cjs` → 28/28.
- `verify-sandbox.cjs` → 74/74.
- `verify-server-hardening.cjs` → 31/31.
- `verify-3.12.8.cjs` → 16/16.
- `verify-menubar.cjs` → 43/43.
- `verify.cjs` → 162 pass / 2 fail (remaining 2 are pre-existing desktop-browser checks, unrelated).

Regression coverage: no `--dir`; Android uses the selected workspace as cwd; desktop uses its
workspace; model/session/prompt preserved; paths with spaces/quotes; no shell injection;
streaming/cancellation; no remote/Zen fallback for Android-local.

## 5. APK

- Built: `gradle assembleDebug --no-daemon` → BUILD SUCCESSFUL (3m 10s).
- Version: `3.19.1-android-v44` (versionCode 31847).
- Artifact: `/sdcard/Download/CodeSpace-v44.apk` (58.9 MB).
- Verified: bundled `assets/codespace-web/js/app.js` contains the model fix, zero `--dir`.

## 6. GitHub upload ZIP

`/sdcard/Download/CodeSpace-v44-github-upload.zip` contains **only** the files that differ from
`github.com/rabiulislamKD/Codespace-Backend` (repo root = core contents), at repo-root paths:

```
agent-server.js
js/app.js
src-js/07-meters-approvals.js
tests/helpers/composer-dom.cjs
tests/termux-execution-v39.test.js
tests/opencode-cli-no-dir-flag-v43.test.js
tests/opencode-model-display-v43.test.js
verify.cjs
```

The Android app (`app/...`) is not part of that GitHub repo, so it is not in the ZIP.

## 7. Device test status

**Not performed from this environment.** No physical-device access here. The APK must be
installed and an OpenCode message sent on the device to confirm the real Termux command no
longer reports the `--dir` error. Diagnostics can be captured to
`/sdcard/Download/codespace-diagnostics.txt`.
