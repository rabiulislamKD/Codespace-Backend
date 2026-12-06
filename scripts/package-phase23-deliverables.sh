#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase23-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase23-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase23-Full-Source.zip \
  CodeSpace-AntiGem-Phase23-GPL-source.zip \
  CodeSpace-AntiGem-Phase23.apk \
  ANTIGEM-PHASE23-ARCHITECTURE-AUDIT.md \
  ANTIGEM-PHASE23-RUNTIME-MATRIX.md \
  ANTIGEM-PHASE23-EXECUTION-REPORT.md \
  ANTIGEM-PHASE23-FILESYSTEM-REPORT.md \
  ANTIGEM-PHASE23-PROCESS-REPORT.md \
  ANTIGEM-PHASE23-SECURITY-REPORT.md \
  ANTIGEM-PHASE23-APP-VALIDATION-REPORT.md \
  ANTIGEM-PHASE23-TEST-REPORT.md \
  ANTIGEM-PHASE23-DEVICE-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE23.txt
cat SHA256SUMS-ANTIGEM-PHASE23.txt
