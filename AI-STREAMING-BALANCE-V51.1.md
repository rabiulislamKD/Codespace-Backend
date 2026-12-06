# CodeSpace AI streaming balance — v51.1

## Scope
Audited the uploaded v51.0 source with emphasis on AI model responsiveness, streaming, OpenCode routing and Android WebView load. The change is deliberately narrow: reduce unnecessary UI work during model streams without slowing the provider request or changing model behavior.

## Finding
Both OpenAI-compatible and Anthropic streaming adapters called the live-update callback for every SSE event/chunk. Fast providers can deliver many small deltas between WebView paint frames, causing avoidable JavaScript/UI work.

## Implemented
- Added `createModelUpdateEmitter()` in `codespace-core-3.18.4/src-js/10-model-adapters.js`.
- Coalesces meaningful streaming updates to approximately 40 ms intervals (~25 callbacks/second maximum).
- First meaningful delta is delivered immediately.
- Final accumulated stream state is flushed when the SSE stream completes.
- Scheduled callbacks are cancelled on stream error/abort.
- OpenAI tool-name bookkeeping is now performed only when a tool-call delta arrives, rather than after ordinary text chunks.
- Rebuilt both desktop and Android bundles from the same 32 source modules; bundles are byte-identical (1,029,163 bytes).
- Android version bumped to versionCode 31871 / `3.19.1-android-v51.1`.

## Explicitly unchanged
- Provider/model selection and CodeSpace Copilot fallback order
- OpenCode CLI routing and Termux bridge
- Request dispatch, network path, retry/backoff and stall timeout
- Prompt construction, conversation history/context, context compression
- User-selected reasoning/Think level and model token limits
- Tool schemas, tool execution and multi-agent round count
- Model generation is not throttled; no artificial delay is added before the first token

## Verification performed
### Node tests
- `tests/model-adapters.test.js`: 25/25
- `tests/opencode-performance.test.js`: 6/6
- `tests/chat-history-render-performance.test.js`: 4/4
- `tests/android-native-stream.test.js`: 4/4
- `tests/opencode-routing.test.js`: 7/7
- `tests/antigem-opencode-bridge.test.js`: 5/5
- Total: 51/51 across six focused test files

### Android source verifiers
- Terminal: 19/19
- Shells/dock: 14/14
- PTY: 36/36
- Touch interactions: 13/13
- Agent bridge: 18/18
- Background resource bounds: 8/8
- Termux native PTY build: 31/31
- Total: 139/139 source assertions

### Other checks
- `node --check` passed for the modified adapter and both generated bundles.
- Desktop and Android bundles are byte-identical.
- ZIP integrity check passed.

## Not verified
- No Android APK was built; this environment has no usable Android Gradle build toolchain.
- No physical-device benchmark was possible. Actual first-token latency, frame pacing, CPU, memory and battery must still be measured on the target Android device.
- The bundle builder reports npm dependencies are absent and xterm.js assets are not included; Android continues to use its inline terminal fallback in this source archive.
- The full repository test suite was not run; only the focused AI/streaming/terminal regression suites above were run.

## Performance interpretation
This change reduces callback frequency and associated UI work. It does not make a remote model generate tokens faster. It preserves immediate first output and does not intentionally add request or token-generation latency.
