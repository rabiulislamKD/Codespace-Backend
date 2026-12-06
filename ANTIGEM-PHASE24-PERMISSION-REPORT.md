# Phase 24 — Permission Report

## 1. Source finding and repair

`requestLocalApproval()` in `smart`/`auto` previously auto-allowed any action starting with `Write `, `Create `, `Move `, `Rename ` or `Read `. That included sensitive actions such as **Create Git commit**, **Create local SQLite database**, **Move or rename**, and binary writes. Phase 24 replaced prefix matching with an explicit safe-action set: `Write file`, `Write text file`, `Write binary file`, `Create file`, `Create folder`. Git/database/rename/signal/package/terminal actions now require the native dialog.

Audit records (`/audit/list`) still contain `AUTO_ALLOW_ALL`, `AUTO_ALLOW_ROUTINE`, `ALLOWED_BY_USER`, `DENIED_OR_TIMEOUT` with no credentials.

## 2. Device permission tests (BLOCKED)

Approval/denial dialogs, no-dialog routine writes, allow-all mode, package install approval, Git modification approval and signal approval all require UI interaction. They are documented in the device record and are **BLOCKED** here.

## 3. Known unresolved source risks

- `/fs/editbatch` and `/index/rename` rely on WebView-side approval and do not call native `requestLocalApproval()`; a direct bridge caller bypasses native audit. Not changed because adding a second dialog would duplicate the existing WebView approval flow.
- `ask` mode is unreachable from the normal UI (coerced to `smart`); denial tests must use non-routine actions.
- SAF mirror sync can wipe mirror-only edits on workspace refresh; documented in `ANTIGEM-PHASE24-SAF-REPORT.md`.
