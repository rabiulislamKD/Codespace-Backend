#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase24-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase24-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase24-Full-Source.zip \
  CodeSpace-AntiGem-Phase24-GPL-source.zip \
  CodeSpace-AntiGem-Phase24.apk \
  ANTIGEM-PHASE24-APP-AUDIT.md \
  ANTIGEM-PHASE24-CHAT-EXECUTION-REPORT.md \
  ANTIGEM-PHASE24-PERMISSION-REPORT.md \
  ANTIGEM-PHASE24-STREAMING-REPORT.md \
  ANTIGEM-PHASE24-CANCELLATION-REPORT.md \
  ANTIGEM-PHASE24-SESSION-ISOLATION-REPORT.md \
  ANTIGEM-PHASE24-SAF-REPORT.md \
  ANTIGEM-PHASE24-RESTART-RECOVERY-REPORT.md \
  ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md \
  ANTIGEM-PHASE24-TEST-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE24.txt
cat SHA256SUMS-ANTIGEM-PHASE24.txt
