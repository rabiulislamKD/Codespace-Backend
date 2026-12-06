#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase19-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase19-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase19-Full-Source.zip \
  CodeSpace-AntiGem-Phase19-GPL-source.zip \
  CodeSpace-AntiGem-Phase19.apk \
  ANTIGEM-PHASE19-DEVICE-TEST-REPORT.md \
  ANTIGEM-PHASE19-PORT-18764-DIAGNOSTIC.md \
  ANTIGEM-PHASE19-RUNTIME-IDENTITY-REPORT.md \
  ANTIGEM-PHASE19-DEV-TOOLS-TEST-REPORT.md \
  ANTIGEM-PHASE19-SECURITY-REPORT.md \
  ANTIGEM-PHASE19-MANUAL-ACCEPTANCE-RESULTS.md \
  ANTIGEM-PHASE19-REMAINING-ISSUES.md \
  ANTIGEM-PHASE19-TEST-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE19.txt
cat SHA256SUMS-ANTIGEM-PHASE19.txt
