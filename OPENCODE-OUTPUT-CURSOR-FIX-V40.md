# OpenCode output cursor fix — CodeSpace source v40

## Confirmed defect in v39

`AndroidOpenCodeRuntime.readSession()` read at most 256 KiB from the output file, then separately read the file's current length and returned that value as the next cursor. If Termux/OpenCode appended output between those operations, the cursor could jump past bytes that had not been returned to the WebView. The old reader also decoded each arbitrary byte slice independently, so a UTF-8 character split across polls could be corrupted.

## Fix

- Snapshot the file length before reading.
- Advance the cursor only by bytes actually consumed by the UTF-8 decoder.
- Retain an incomplete trailing UTF-8 sequence by leaving its bytes unconsumed; the next poll rereads them with the newly appended bytes.
- Flush the decoder only after the process exit marker exists, when stdout is closed.
- Preserve the 256 KiB bounded read to avoid large allocations.

## Scope and limitation

This fixes a confirmed CodeSpace output-bridge data-loss race. It does not establish that the race caused the reported provider-side `ECONNRESET`; that error may still originate inside OpenCode's provider HTTP transport. No provider, model, credentials, MCP tools, or Termux launch configuration were changed.

## Verification

- Added focused Node regression guards for byte-accurate cursor advancement and split UTF-8 handling.
- Android Gradle compilation/device execution must still be run in an Android build environment; this container has no Gradle executable or Android SDK configured.

### Verification results in this container

- Focused output-cursor Node tests: **2/2 passed**.
- Standalone Kotlin harness using the same reader implementation: **passed** for an emoji split across polls and a 300,000-byte output split across bounded reads.
- Selected Android CLI command-builder tests: **7/7 passed** after updating stale test fixtures for the existing MCP token and `--standalone` arguments.
- Full `npm test`: **incomplete** — the process exceeded the 300-second execution limit after reporting test 437. The captured run also reported 10 pre-existing source-layout/baseline assertion failures in Phase 12/13/20–24/26 tests; these are outside this OpenCode output-reader change.
- Android Gradle build and on-device verification were not possible here because this environment has no Gradle executable or configured Android SDK.
