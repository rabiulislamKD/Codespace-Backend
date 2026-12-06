# CodeSpace Android v51.2 — Live AI Streaming Render Fix

## Scope

Fix the visible AI streaming path in the Android WebView chat. Provider adapters already emit incremental accumulated text; the previous `liveBegin()` only retained each update and did not paint it into the chat until the final assistant message was appended.

## Changes

- Render the first non-empty user-facing text update immediately in a provisional assistant message.
- Coalesce subsequent DOM/Markdown renders to a maximum of approximately 25 updates per second (40 ms interval).
- Use the existing Markdown renderer and existing internal-context cleanup.
- Strip `<think>` content, including an unfinished reasoning block, before rendering provisional text.
- Do not read or render the provider `reasoning` field.
- Remove the provisional message and pending timer when the model round ends; the existing final message is then committed through the normal history path.
- Clear provisional output when a stream reset/empty update is received.
- Pass the current user prompt and selected model label into the live renderer.
- Rebuild both desktop and Android browser bundles from the canonical modular sources; verify they are byte-identical.
- Bump Android version metadata to `3.19.1-android-v51.2` / versionCode `31872`.

## Validation

- New focused live-render tests: 3/3 passed (immediate first paint, 40 ms coalescing, reasoning/context exclusion, reset and cleanup).
- Focused regression group: 12/12 passed, including native Android streaming transport and Android parity-preservation tests.
- JavaScript syntax checks passed for the modified modules and generated Android bundle.
- Desktop and Android generated browser bundles are byte-identical.
- Full core suite: 678 passed, 10 failed, 2 skipped (690 tests total). The failing cases were in existing unrelated release/phase/Termux/runtime verification areas; no baseline run was available to establish whether they predated this patch. The full suite was not green.
- Android Gradle/APK build and physical-device AI streaming test were not run. The supplied environment lacks the complete Android build toolchain; xterm vendor dependencies are also absent, so the existing inline terminal fallback remains unchanged.

## Expected behavior

With a genuinely streaming provider response, the chat should now show the first user-facing text as soon as the first text delta reaches the WebView, then refresh at up to 25 fps. This is a source-level implementation and automated test result, not a claim of successful installed-device verification. A provider that returns a non-streaming response will still appear only when that response is received.
