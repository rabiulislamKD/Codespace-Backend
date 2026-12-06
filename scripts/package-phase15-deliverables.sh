#!/bin/bash
# Phase 15 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 15 deliverable.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase15-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase15-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase15-Full-Source.zip \
  CodeSpace-AntiGem-Phase15-GPL-source.zip \
  CodeSpace-AntiGem-Phase15.apk \
  ANTIGEM-PHASE15-APP-INTEGRATION-REPORT.md \
  ANTIGEM-PHASE15-DEVICE-TEST-REPORT.md \
  ANTIGEM-PHASE15-CAPABILITY-PARITY-MATRIX.md \
  ANTIGEM-PHASE15-SECURITY-REPORT.md \
  ANTIGEM-PHASE15-TEST-REPORT.md \
  ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE15.txt
cat SHA256SUMS-ANTIGEM-PHASE15.txt
