#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase20-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase20-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase20-Full-Source.zip \
  CodeSpace-AntiGem-Phase20-GPL-source.zip \
  CodeSpace-AntiGem-Phase20.apk \
  ANTIGEM-PHASE20-OPENCODE-VERSION-AUDIT.md \
  ANTIGEM-PHASE20-FREE-MODEL-DIAGNOSTIC.md \
  ANTIGEM-PHASE20-AUTHENTICATION-REPORT.md \
  ANTIGEM-PHASE20-AUTH-ARCHITECTURE-REPORT.md \
  ANTIGEM-PHASE20-NATIVE-AUTH-REPORT.md \
  ANTIGEM-PHASE20-FREE-MODEL-TEST-REPORT.md \
  ANTIGEM-PHASE20-SECURITY-REPORT.md \
  ANTIGEM-PHASE20-IMPLEMENTATION-REPORT.md \
  ANTIGEM-PHASE20-TEST-REPORT.md \
  ANTIGEM-PHASE20-REMAINING-ISSUES.md \
  > SHA256SUMS-ANTIGEM-PHASE20.txt
cat SHA256SUMS-ANTIGEM-PHASE20.txt
