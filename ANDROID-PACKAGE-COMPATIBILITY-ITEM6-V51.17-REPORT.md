# CodeSpace Android — Item 6: Node.js and Python package compatibility

**Release:** `3.19.1-android-v51.17`  
**Android versionCode:** `31887`  
**Baseline:** Item 5 Browser DevTools source package built from CodeSpace v51.16  
**Scope:** Android runtime package installation and dependency compatibility only

## Executive result

The existing Android package managers were audited and retained. No duplicate npm or pip installer was introduced. Four compatibility corrections were applied:

1. Node package SemVer prerelease identifiers now compare according to SemVer 2.0 identifier ordering. Numeric identifiers compare numerically (`alpha.10` sorts after `alpha.2`), numeric identifiers sort before non-numeric identifiers, and shorter equal-prefix identifier lists sort first. Invalid numeric prerelease identifiers with leading zeroes are rejected.
2. Python dependency marker evaluation now uses the PEP 508 substring direction for `in` and `not in`, and normalizes supported comparisons when the quoted string appears on the left.
3. The embedded Python target is pinned in the resolver to CPython `3.13.16`, matching the Chaquopy 17.2.0 runtime line. `python_full_version` markers use that exact version rather than failing as unknown.
4. PyPI selection now searches stable releases for a non-yanked `py3-none-any` wheel which is within the installer size limit and whose `Requires-Python` metadata accepts CPython 3.13.16. A newer release which is source/native-only, yanked, oversized or Python-incompatible no longer blocks selection of an older installable wheel.

## Existing capabilities retained

### Node.js packages

- Official HTTPS npm registry only; SHA-512 or SHA-1 integrity verification.
- Bounded metadata, tarball, extraction, file-count, dependency-depth, dependency-count and workspace limits.
- Regular and optional dependency resolution, minimal lockfile v3 updates, serialized writes and rollback of failed dependency trees.
- Lifecycle scripts remain disabled. Native `.node` add-ons, Git/URL/local/workspace/alias sources, npm CLI commands, `.bin` wrappers and complete peer-dependency solving remain unsupported.
- This remains a constrained registry installer, not full npm.

### Python packages

- Official PyPI API and file host; SHA-256 wheel verification.
- Universal `py3-none-any` wheels only, with bounded dependency resolution and archive/file/storage limits.
- PEP 440 constraints and a bounded PEP 508 marker subset; unsupported metadata fails closed.
- `Requires-Python` is checked against the configured CPython 3.13.16 target before selecting a wheel.
- Native wheels/extensions, source distributions, build backends, extras, direct URL/VCS dependencies and full pip semantics remain unsupported.
- This remains a bounded pure-Python wheel installer, not full pip.

## Runtime/dependency compatibility review

- Chaquopy `17.2.0` is already the latest documented stable plugin in the checked source; no upgrade was needed. Its 17.1.0 release updated the CPython 3.13 runtime to `3.13.16`, and 17.2.0's release notes list CA bundle and pip updates without a later Python patch change.
- The app remains on the full Node.js Mobile `24.22.1-0` Android build (Node 24 LTS). A Node 26.12.1-0 mobile prerelease exists, but it is a different runtime line and was not adopted as a blind major upgrade; CodeSpace depends on the full runtime feature contract including Inspector and SQLite. A Node major upgrade needs a separate Android ABI, Inspector, SQLite and package interoperability validation.
- No package manager library or extra Android dependency was added.

## Verification performed

| Check | Result |
|---|---:|
| Root Android/source verifier scripts | 51/51 passed |
| Node package installer integration verifier | 26/26 passed |
| Python package installer integration verifier | 32/32 passed |
| Focused Node regression tests (six files) | 104 passed, 0 failed |
| Phase 26 native permission/source regression suite | Passed within the 98-test run |
| Browser async bridge regression tests | 7/7 passed within the 98-test run |
| Desktop/Android generated JS bundle parity | Unchanged from item 5; byte-identical source copies retained |

The focused Node tests and repository verifiers are source-level checks. They do not execute the Kotlin package manager against a live registry or Android interpreter.

## Second review

A separate review checked:

- SemVer prerelease numeric/alphanumeric ordering, list-length ordering, invalid leading-zero handling, and stable-version precedence;
- Python marker operand direction, reversed comparisons, exact `python_full_version`, and fail-closed handling for unsupported variables/operators;
- PyPI candidate fallback when latest releases have no supported wheel, are yanked, exceed the configured download cap, or declare incompatible `Requires-Python`;
- wheel hash verification remains before extraction;
- archive path checks, bounded extraction and staging/rollback paths remain intact;
- dependency mutation serialization, approval routes, SAF execution-mirror handling, and the existing package UI were not duplicated or bypassed;
- item 5's asynchronous browser bridge tests were updated to model the shipped non-blocking callback API, and the phase-26 intentional-change allowlist records the item-5 bridge/tool-description edits.

## Not verified in this environment

- No Android Gradle build, APK build, install, emulator or physical-device test.
- No Kotlin Android compilation; the environment has no Gradle executable or Android SDK/ADB toolchain.
- No live npm or PyPI download/install, no Node package execution smoke test, and no Python import smoke test on Android.
- The complete 84-file Node suite was not run in this pass; the exact focused test set above is reported instead.

**Release status:** v51.17 is a source-tested compatibility improvement, not an APK/device-certified release. Full npm/pip compatibility is still intentionally not claimed.
