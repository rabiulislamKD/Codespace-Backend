#!/bin/bash
# Phase 12 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 12 deliverable.
# The GPL archive and debug APK are produced by Gradle.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase12-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase12-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase12-Full-Source.zip \
  CodeSpace-AntiGem-Phase12-GPL-source.zip \
  CodeSpace-AntiGem-Phase12.apk \
  ANTIGEM-PHASE12-ARCHITECTURE.md \
  ANTIGEM-PHASE12-IMPLEMENTATION-REPORT.md \
  ANTIGEM-PHASE12-TEST-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE12.txt
cat SHA256SUMS-ANTIGEM-PHASE12.txt
