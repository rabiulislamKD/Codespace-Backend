# Phase 20 — OpenCode Version Audit

## 1. Executables inspected

| Path | Type | Version / result |
| --- | --- | --- |
| `/data/data/com.tom.rv2ide/files/usr/bin/opencode` | 424-byte shell wrapper | Executes `$HOME/opencode-test/opencode2.bin`; reports `opencode vv2.0.32-android-termux.1` |
| `/data/data/com.tom.rv2ide/files/home/opencode-test/opencode2` | 1,068-byte wrapper for the official Android/Termux OpenCode 2 CLI | Points to `opencode2.bin` with Termux `PREFIX`/`LD_LIBRARY_PATH` setup |
| `/data/data/com.tom.rv2ide/files/home/opencode-test/opencode2.bin` | 202,503,936-byte executable | `opencode vv2.0.32-android-termux.1` |
| `/data/data/com.termux/files/usr/bin/opencode` | App-launched path from `AndroidOpenCodeRuntime.kt:47` | Not readable from this sandbox; user diagnostics previously reported `v2.3.0` at this path |

`command -v opencode` resolves only to the app-private wrapper above. No `opencode-ai` npm package is installed globally (`npm list -g` shows no opencode entry); the CLI is a bundled official Android/Termux binary, not an npm-installed v1 package.

## 2. v1/v2 determination

- The historically reported `opencode-ai@1.19.5` is **not** the active executable in this environment.
- The shell-visible binary is **v2** (`2.0.32-android-termux.1`).
- The CodeSpace app-reported CLI (from user diagnostics) is **v2.3.0**.
- Both are v2. No v1 executable was found or launched.

## 3. What CodeSpace actually launches

`AndroidOpenCodeRuntime.kt:47` defines `TERMUX_OPCODE_PATH = /data/data/com.termux/files/usr/bin/opencode`. `probeTermux()` runs that binary with `--version` through a Termux login shell (`bash -lc`) so PATH and `LD_LIBRARY_PATH` are initialized. This is the official CLI path, not an unrelated fork.

## 4. Conclusion

No upgrade is required. No CLI upgrade or credential change was required. Installing a replacement v2 CLI would risk disturbing a working official installation and user configuration. No model, provider, key or credential was changed.

## 5. Classification

| Check | Status |
| --- | --- |
| Active executable identified | **PASS** |
| Active executable is official v2, not v1 | **PASS** |
| npm `opencode-ai@1.19.5` present | **NOT PRESENT** |
| Upgrade needed | **NO** |
| User configuration/credentials modified | **NO** |
