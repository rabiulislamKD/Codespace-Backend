#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase22-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase22-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase22-Full-Source.zip \
  CodeSpace-AntiGem-Phase22-GPL-source.zip \
  ANTIGEM-PHASE22-LINUX-AUDIT.md \
  ANTIGEM-PHASE22-CAPABILITY-MATRIX.md \
  ANTIGEM-PHASE22-ARCHITECTURE-DECISION.md \
  ANTIGEM-PHASE22-INSTALLATION-REPORT.md \
  ANTIGEM-PHASE22-SECURITY-REPORT.md \
  ANTIGEM-PHASE22-TEST-REPORT.md \
  ANTIGEM-PHASE22-DEVICE-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE22.txt
cat SHA256SUMS-ANTIGEM-PHASE22.txt
