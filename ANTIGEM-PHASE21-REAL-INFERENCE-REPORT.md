# Phase 21 — Real Free-Model Inference Report

## 1. Actual command executed on this ARM64 Android 14 device

```
opencode run --standalone --format json --model opencode/hy4-flash-free -- "Reply with exactly OK."
```

- No `OPENCODE_CONFIG` was supplied.
- No CodeSpace external API key was supplied.
- Native OpenCode auth was used as-is.
- Version: `opencode vv2.0.32-android-termux.1`.
- Model `opencode/hy4-flash-free` was taken from the live `opencode models` output, not hardcoded without verification.

## 2. Real result

Process exit code: **0**

Captured JSONL (credential-safe):

```json
{"type":"step_start","timestamp":1795656413282,"sessionID":"ses_dea89a0fdffeeo6sQJDcXic8OY","part":{"id":"prt_215767062001akPl7T6o3plE4v","sessionID":"ses_dea89a0fdffeeo6sQJDcXic8OY","messageID":"msg_21576652c001dxW5a2e4wjyyOQ","type":"step-start"}}
{"type":"text","timestamp":1795656413487,"sessionID":"ses_dea89a0fdffeeo6sQJDcXic8OY","part":{"id":"prt_21576652c001dxW5a2e4wjyyOQ_text-0","sessionID":"ses_dea89a0fdffeeo6sQJDcXic8OY","messageID":"msg_21576652c001dxW5a2e4wjyyOQ","type":"text","text":"OK","time":{"start":1795656410466,"end":1795656413487}}}
```

Observed model response: **`OK`**  
Observed session ID: `ses_dea89a0fdffeeo6sQJDcXic8OY`

This is a real inference result from the official CLI using native authentication and no external API key. This was not initiated through the CodeSpace chat UI/WebView.

## 3. Important limitation

This command was executed from the device shell using the **exact launcher shape** CodeSpace builds, but it was **not** initiated through the CodeSpace chat UI/WebView. Therefore:

- CLI-side real inference: **PASS**
- CodeSpace chat-path end-to-end delivery to the correct chat session: **BLOCKED** (no UI automation, no adb/input injection in this sandbox)

No mocked response was used; the JSONL above is the actual command output.

## 4. Error classification

No provider error occurred, so no 401/403/429/`provider.free-limit`/`retryAfterMs` was observed. Quota state is therefore not claimed beyond “this request succeeded.”
