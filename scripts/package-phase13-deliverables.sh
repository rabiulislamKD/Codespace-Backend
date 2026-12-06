#!/bin/bash
# Phase 13 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 13 deliverable.
# The GPL archive and debug APK are produced by Gradle.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase13-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
# Remove any zero-length junk files with non-portable names from stale staging.
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase13-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase13-Full-Source.zip \
  CodeSpace-AntiGem-Phase13-GPL-source.zip \
  CodeSpace-AntiGem-Phase13.apk \
  ANTIGEM-PHASE13-CAPABILITY-PARITY-MATRIX.md \
  ANTIGEM-PHASE13-IMPLEMENTATION-REPORT.md \
  ANTIGEM-PHASE13-TEST-REPORT.md \
  ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md \
  > SHA256SUMS-ANTIGEM-PHASE13.txt
cat SHA256SUMS-ANTIGEM-PHASE13.txt
