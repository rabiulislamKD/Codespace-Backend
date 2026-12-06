#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase21-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase21-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase21-Full-Source.zip \
  CodeSpace-AntiGem-Phase21-GPL-source.zip \
  CodeSpace-AntiGem-Phase21.apk \
  ANTIGEM-PHASE21-ROOT-CAUSE-REPORT.md \
  ANTIGEM-PHASE21-AUTH-VALIDATION-REPORT.md \
  ANTIGEM-PHASE21-REAL-INFERENCE-REPORT.md \
  ANTIGEM-PHASE21-STREAMING-REPORT.md \
  ANTIGEM-PHASE21-SECURITY-REPORT.md \
  ANTIGEM-PHASE21-TEST-REPORT.md \
  ANTIGEM-PHASE21-DEVICE-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE21.txt
cat SHA256SUMS-ANTIGEM-PHASE21.txt
