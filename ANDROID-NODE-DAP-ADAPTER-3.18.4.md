# Android Local Node.js DAP adapter

The Android Local service now exposes a bounded Debug Adapter Protocol-shaped request/event bridge over the bundled Node.js Mobile Inspector WebSocket transport.

## Routes

- `POST /runtime/node/dap/initialize` — returns adapter capabilities before attach.
- `POST /runtime/node/dap/attach` — approval-gated attach to a running Node Inspector port; enables Runtime and Debugger domains.
- `POST /runtime/node/dap/request` — maps supported DAP commands to CDP and returns a DAP response envelope (`seq`, `request_seq`, `command`, `success`, `body`).
- `POST /runtime/node/dap/events` — drains bounded DAP event queue after translating CDP paused/resumed, exception and scriptParsed notifications.
- `POST /runtime/node/dap/disconnect` — removes breakpoints and closes the Inspector transport.

Supported commands: initialize capabilities, configurationDone, threads, stackTrace, scopes, variables, evaluate, setBreakpoints, continue, next, stepIn, stepOut, pause, loadedSources, exceptionInfo, disconnect and terminate. Stack frames and variable references are valid while the corresponding paused state remains active. Breakpoints use source URL matching and zero-based CDP line numbers. Evaluation is limited to 16 KB expressions. Debugger attach and state-changing/evaluation commands require native approval.

## Boundaries

- The Android Local editor now provides an integrated Node Debug dock. It launches the active `.js`, `.cjs` or `.mjs` file under `--inspect-brk`, waits for the local Inspector target, attaches the DAP adapter, installs editor gutter breakpoints before resuming, and exposes pause/continue/step controls, stack frames, scopes/variables, expression evaluation and debug output. It is a native API-backed panel, not a standalone VS Code Debug Adapter executable or a general-purpose cross-runtime debugger.
- Only the Node.js Inspector target is supported; Python, browser and remote Render debugging are not.
- One Node main thread is exposed. Worker threads, terminate/restart, step-back, data/function breakpoints, setVariable, REPL input and full source-map remapping are not implemented.
- `loadedSources` reflects scripts observed through Inspector events. Source path/URL mapping is basic and can differ for generated, bundled or source-mapped code.
- The underlying process runs under the Android app UID, not a separate OS sandbox. Only attach to code you trust.
- This addition has static/source checks only in this environment. A full Android SDK build, physical-device launch test, and real Node Inspector/DAP interoperability test remain required. Approval dialogs appear for launch, attach, breakpoint mutation, execution control and expression evaluation.

## Verification

Run `node verify-android-node-dap.cjs` from the source root.
