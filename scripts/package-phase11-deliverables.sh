#!/bin/bash
# Phase 11 packaging helper. Produces the full-source archive in the parent
# directory and a SHA-256 manifest for every Phase 11 deliverable.
# The GPL archive is produced by Gradle (app/build.gradle).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase11-source-stage"
rm -rf "$STAGE"
mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' \
    --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase11-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase11-Full-Source.zip \
  CodeSpace-AntiGem-Phase11-GPL-source.zip \
  CodeSpace-AntiGem-Phase11.apk \
  CodeSpace-v47.7-Phase11/ANTIGEM-CODESPACE-CAPABILITY-MATRIX.md \
  CodeSpace-v47.7-Phase11/ANTIGEM-PHASE11-IMPLEMENTATION-REPORT.md \
  CodeSpace-v47.7-Phase11/ANTIGEM-PHASE11-TEST-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE11.txt
cat SHA256SUMS-ANTIGEM-PHASE11.txt
