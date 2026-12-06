#!/bin/bash
# Phase 16 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 16 deliverable.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase16-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase16-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase16-Full-Source.zip \
  CodeSpace-AntiGem-Phase16-GPL-source.zip \
  CodeSpace-AntiGem-Phase16.apk \
  ANTIGEM-PHASE16-DEVICE-ACCEPTANCE-REPORT.md \
  ANTIGEM-PHASE16-TEST-REPORT.md \
  ANTIGEM-PHASE16-SECURITY-REPORT.md \
  ANTIGEM-PHASE16-CAPABILITY-PARITY-MATRIX.md \
  ANTIGEM-PHASE16-REMAINING-ISSUES.md \
  ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE16.txt
cat SHA256SUMS-ANTIGEM-PHASE16.txt
