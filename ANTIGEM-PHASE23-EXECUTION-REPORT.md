# Phase 23 — Execution Report

## 1. Changes made

- Added `/runtime/capabilities` and `/process/status` native routes; both reuse existing checks (`AndroidOpenCodeRuntime.status`, `localRuntimeStatus`, `AndroidNodePackageManager.status`, `Class.forName`, PTY JNI probe).
- Added agent tools `runtime_capabilities`, `node_exec`, `python_exec`, `git_status`, `git_diff` that call existing native routes with existing approvals.
- Fixed Node service cwd validation to accept the configured device-storage workspace while keeping canonical containment.
- Added real PTY detection; corrected npm capability reporting (`supportsNpmRegistryInstall`).
- Preserved non-zero result text and actual engine/model values in chat rendering.

## 2. Runtime selection behavior

The agent can now read real capabilities before selecting: Termux shell for shell commands, Node.js Mobile for `.js/.cjs/.mjs` or inline JS, Chaquopy Python for `.py`/inline Python, JGit routes for Git, npm/PyPI installers for packages, existing OpenCode launcher for model turns, and native PTY for interactive terminals. No runtime claims another runtime's packages.

## 3. Verification

Automated suite confirms routes, tool definitions, dynamic reporting, Node cwd fix, CLI compatibility and GPL metadata. Full regression counts are in `ANTIGEM-PHASE23-TEST-REPORT.md`.

## 4. Not verified in app

Actual chat-driven runtime selection, approval dialogs and output delivery require UI automation; classified **BLOCKED** in `ANTIGEM-PHASE23-DEVICE-CHECKLIST.md`. Shell-level CLI capability checks are not substituted for app-level validation.
