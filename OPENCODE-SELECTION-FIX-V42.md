# OpenCode chat-engine selection fix — v42

**Version:** 3.19.0-android-v42 (versionCode 31845)
**Symptom:** In the chat composer, tapping the enabled **OpenCode** item in the engine selector
left **CodeSpace** selected. Confirmed on a physical Android device against v41.

## Root cause (reproduced, not guessed)

The engine selector commits selection through `setRoute('opencode')` → `toggleOpenCode()`.
In v41 the native path began with an **unconditional** `await refreshOpenCodeStatus()`:

```js
await refreshOpenCodeStatus();          // v41: always launched a NEW Termux probe
let status = lastOpenCodeStatus || {};
if (nativeMode) {
  if (!opencodeRuntimeAvailable()) { addErr(...); return; }   // <-- veto
  selectOpenCodeLocal(status);
}
```

`refreshOpenCodeStatus()` runs `/opencode/status`, which starts a real Termux
`RUN_COMMAND` (`bash -lc 'opencode --version'`, up to `PROBE_TIMEOUT_MS = 25000`).
Opening the menu already fired one probe. Because the v41 "single-flight" guard only
de-duplicates *concurrent* probes, the **tap** started a **second** probe. When that
second probe returned a non-OK state (Termux busy / no response), it **overwrote the
valid cached OK status**, so `opencodeRuntimeAvailable()` became false and the
availability gate returned *before* `selectOpenCodeLocal()` ran. Result: the menu had
shown OpenCode as ready, the tap was received, but the canonical selection stayed
CodeSpace.

This was reproduced with the real `src-js` fragments loaded into a bubbling DOM
(`tests/helpers/composer-dom.cjs`): with a menu-open probe OK and a failing tap probe,
`S.openCodeCLI` stayed `false` and the label stayed `CodeSpace`.

## Fix

`toggleOpenCode()` (native/Android-local branch) is now **cached-first**:

1. If `opencodeRuntimeAvailable()` is already true from the authoritative cached
   status (populated by the boot probe and the menu-open probe), commit the selection
   **immediately** — no new probe, no wait.
2. Otherwise, await an already-in-flight probe (never start a new one), and only if we
   still have no valid status run **exactly one** real probe, then re-check.
3. If it is still unavailable, block with a clear, actionable error and **no** Zen/remote
   fallback (unchanged requirement).

The same cached-first rule is applied to the send path (`runOpenCodeChat`) so a transient
probe cannot block a dispatch either. The send path keeps its safety behaviour: if the
runtime is genuinely unavailable it refuses the dispatch, shows a clear reason, and does
not silently route to CodeSpace/Zen.

No new selection variable was introduced. `S.openCodeCLI` remains the single source of
truth read by `currentRoute()`, the selector render, and `send()`.

## Diagnostic logging (temporary)

Unique prefix `[OPENCODE_SELECT_V42]`, filter with `adb logcat | grep OPENCODE_SELECT_V42`.
Emitted by: `menu:click`, `setRoute:enter`/`setRoute:done`, `toggleOpenCode:enter`,
`availability:cached`, `availability:cached-miss`, `availability:after-probe`,
`toggleOpenCode:BLOCKED`, `selectOpenCodeLocal:enter`, `selectOpenCodeLocal:after-assign+save`
(includes the value read back from `localStorage`), `selectOpenCodeLocal:after-ui-sync`
(includes the rendered button route/label), `syncOpenCodeUI:render`, and the probe lifecycle
(`probe:start`/`probe:done`/`probe:error`).

## Files changed

- `src-js/19-activitybar-composer.js` — cached-first availability in `toggleOpenCode` and
  `runOpenCodeChat`; new `awaitOpenCodeStatusIfInFlight()`; `[OPENCODE_SELECT_V42]` diagnostics.
- `tests/helpers/composer-dom.cjs` (new) — bubbling mini-DOM + native-bridge stub that loads the
  real `src-js` fragments and dispatches real `pointerdown`/`click` events.
- `tests/opencode-tap-selection-v42.test.js` (new) — 12 tests driving the real menu-item event path.
- `tests/opencode-selection-v41.test.js`, `tests/opencode-routing.test.js` — provide the new helper
  to the VM harnesses.
- `app/build.gradle` — versionCode 31845 / versionName `3.19.0-android-v42`.

## Verification

- `node --test tests/*.test.js` → **158/158 pass** (incl. the 12 new real-event-path tests).
- `verify-android-folder-bridge.cjs` 28/28, `verify-sandbox.cjs` 74/74,
  `verify-server-hardening.cjs` 31/31, `verify-3.12.8.cjs` 16/16, `verify-menubar.cjs` 43/43.
- Empirical tap simulation: runtime-OK → selected; flaky second probe → **now selected** (was the bug).

Physical-device verification must be performed by the user (no device access from the build host).
