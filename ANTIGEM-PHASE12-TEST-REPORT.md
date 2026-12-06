# AntiGem × CodeSpace Phase 12 — Test Report

Date: 2026-11-24
Working tree: `/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase12`
Upstream pin: `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`
Pinned bridge SHA-256: `1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014`

## 1. Test philosophy

Phase 12 tests deliberately separate **agent reasoning** from **evidence**. OpenCode role replies are supplied as controlled text in a VM, but every repaired file, snapshot, git status/diff, history record and verification command is real. Test fixtures are real temporary directories with real Git repositories and real package manifests. Verification executes real `node --test` and `npm test` child processes and checks their real exit codes and output. A scripted claim such as "fixed" never passes a test by itself.

Nested-test pollution is prevented by deleting `NODE_TEST_CONTEXT` and `NODE_TEST_REPORTER` from the child environment; otherwise Node 24 skips fixture files.

## 2. Dedicated Phase 12 suite

Command:

```sh
node --test codespace-core-3.18.4/tests/antigem-phase12-autonomous-repair.test.js
```

Result: **11 tests, 11 pass, 0 fail** (14.46 s).

| Test | What it proves |
| --- | --- |
| conservative intent detection | Only explicit fix/repair/autofix/phase12 prefixes or verb+noun repair requests route; normal chat stays on Phase 11 |
| real inspection | Manifest, file read, log discovery, error token, line location, git status and derived test commands come from real FS data |
| diagnosis | Confirmed cause requires location evidence plus absent symbol/syntax/assertion marker; unsupported leads remain hypotheses |
| planning | Sensitive paths and dirty user files without evidence are excluded from the repair target list |
| snapshot | Exact pre-change file content is stored in app-private storage and loaded back correctly |
| successful repair | Five distinct real OpenCode sessions, real file write and real passing `node --test`/`npm test` runs are required |
| denial | Denying plan approval prevents snapshots, writes and all editing sessions |
| bounded correction | A first real verification failure triggers exactly one correction in the same repair session, followed by real re-verification |
| rollback | Persistent failure restores the exact pre-change file content from the app-private snapshot after separate approval |
| CLI fallback rejection | A CLI-fallback result is rejected as a Phase 12 agent result and cannot produce a success claim |
| headless integration | Only existing native/bridge APIs are used; no token, secret or UI asset appears in the engine path |

## 3. Regression suites

| Suite | Command | Result |
| --- | --- | --- |
| Full CodeSpace JS suite | `cd codespace-core-3.18.4 && npm test` | **336 tests, 336 pass, 0 fail** |
| Phase 11 reliability suite | `node --test codespace-core-3.18.4/tests/antigem-phase11-reliability.test.js` | **17 tests, 17 pass, 0 fail** |
| Android parity/static audit | included in full suite | passed after Phase 12 module count (31) and archive name updates |
| Termux integration audit | included in full suite | passed after debug build produced the merged debug manifest |

During the first full-suite run from the fresh source extraction, three static/build-dependent checks failed because (a) the intentional 31st module and Phase 12 GPL archive name were not yet reflected in older assertions, and (b) `app/build/intermediates/.../AndroidManifest.xml` did not exist before an APK build. Those assertions were updated for the intentional changes and the suite was rerun after the successful build; all 336 tests pass.

## 4. Android build

Command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle assembleDebug --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 7m 37s**, 50 actionable tasks executed.

- Kotlin compilation succeeded, including the five new Phase 12 routes and helper methods in `MainActivity.kt`.
- APK: `app/build/outputs/apk/debug/app-debug.apk` (65,314,374 bytes).
- WebView bundle rebuilt from 31 ordered modules (923,065 bytes).
- Existing NDK `llvm-strip` warnings on this Android host were non-fatal; libraries were packaged unstripped, as in Phase 11. No Phase 12 source error was reported.

GPL archive command:

```sh
/data/data/com.tom.rv2ide/files/home/gradle-8.9/bin/gradle buildAntiGemOpenCodeGplArchive --no-daemon --offline
```

Result: **BUILD SUCCESSFUL in 40 s**, bridge verification confirmed the pinned hash. Archive: `app/build/gpl/CodeSpace-AntiGem-Phase12-GPL-source.zip` (525,079 bytes).

## 5. Security/static checks actually exercised

- Pinned bridge hash verified by Gradle before packaging.
- No token/credential string is read, logged or persisted by the Phase 12 engine (dedicated test + source audit).
- Snapshot path guard and sensitive-path exclusions verified in tests and Kotlin source audit.
- Loopback-only bridge unchanged; no new socket/server code introduced.
- UI preservation audited by static tests: no new controls or DOM additions; the only composer change is a routing guard.
- CLI fallback remains available for normal chat but is explicitly rejected as a Phase 12 orchestration result.

## 6. Not verified (device-dependent)

No physical Android device was available during this phase. Therefore the following are **not claimed as verified**:

- live Termux permission dialogs triggered by the running app;
- live AntiGem bridge start/SSE stream on device;
- live model turn from any provider;
- real on-device execution of a repair and its project test suite;
- installation and launch of the produced APK on a physical device.

The delivered evidence is source-level, VM-level with real FS/Git/subprocess effects, and a real successful offline Gradle build. Live-device verification remains a separate acceptance step.
