#!/bin/bash
# Phase 14 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 14 deliverable.
# The GPL archive and debug APK are produced by Gradle.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase14-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase14-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase14-Full-Source.zip \
  CodeSpace-AntiGem-Phase14-GPL-source.zip \
  CodeSpace-AntiGem-Phase14.apk \
  ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md \
  ANTIGEM-PHASE14-CAPABILITY-PARITY-MATRIX.md \
  ANTIGEM-PHASE14-IMPLEMENTATION-REPORT.md \
  ANTIGEM-PHASE14-SECURITY-REPORT.md \
  ANTIGEM-PHASE14-TEST-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE14.txt
cat SHA256SUMS-ANTIGEM-PHASE14.txt
