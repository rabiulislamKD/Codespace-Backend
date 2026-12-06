# Phase 22 — Device Checklist

No Phase 22 runtime change was made, so no new app-level device test is mandatory. These checks remain useful for confirming that the existing Termux path was not regressed.

| Workflow | Status | Evidence |
| --- | --- | --- |
| AntiGem rootfs URL/size/format identified from pinned source | **PASS** | `ANTIGEM-PHASE22-LINUX-AUDIT.md` with file:line evidence |
| 400 MB rootfs downloaded/extracted on device | **NOT APPLICABLE** | deliberately not started |
| Existing Termux OpenCode launch regression | **PASS (source) / NOT TESTED (live)** | Phase 21 real inference still valid; no launcher change |
| Native-auth free-model inference regression | **PASS (Phase 21)** | `opencode run --standalone`, text `OK` |
| APK/GPL/checksum verification | see test report | build and sha256 outputs |
| Optional Linux runtime app-level tests | **NOT APPLICABLE** | no integration was implemented |
| User approval for external install | **NOT APPLICABLE** | no install attempted |

Manual device checks if desired: launch the existing app, run a free-model chat message, confirm native auth and response delivery, and confirm no new runtime/install UI appeared.
