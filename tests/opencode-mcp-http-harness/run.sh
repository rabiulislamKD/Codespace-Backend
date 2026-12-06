#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
OUT="${TMPDIR:-/tmp}/codespace-opencode-mcp-http-harness.jar"
KOTLINC="${KOTLINC:-kotlinc}"
command -v "$KOTLINC" >/dev/null 2>&1 || { echo "kotlinc is required for this JVM harness" >&2; exit 127; }
"$KOTLINC" \
  "$ROOT/tests/opencode-mcp-http-harness/org/json/JsonMini.kt" \
  "$ROOT/tests/opencode-mcp-http-harness/org/json/JSONObject.kt" \
  "$ROOT/tests/opencode-mcp-http-harness/org/json/JSONArray.kt" \
  "$ROOT/app/src/main/java/com/codespace/android/AndroidOpenCodeMcpGateway.kt" \
  "$ROOT/tests/opencode-mcp-http-harness/McpGatewayHttpHarness.kt" \
  -include-runtime -d "$OUT"
java -jar "$OUT"
