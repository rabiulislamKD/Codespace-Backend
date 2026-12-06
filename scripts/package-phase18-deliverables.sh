#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$(dirname "$ROOT")"
STAGE="/data/data/com.tom.rv2ide/files/usr/tmp/opencode/phase18-source-stage"
rm -rf "$STAGE"; mkdir -p "$STAGE"
tar -C "$ROOT" --exclude='./app/build' --exclude='./.gradle' --exclude='./.kotlin' --exclude='*/node_modules' -cf - . | tar -C "$STAGE" -xf -
find "$STAGE" -maxdepth 2 -type f -size 0 -print0 | xargs -0 -r rm -f
cd "$STAGE"
jar --create --file "$OUT/CodeSpace-AntiGem-Phase18-Full-Source.zip" .
cd "$OUT"
sha256sum \
  CodeSpace-AntiGem-Phase18-Full-Source.zip \
  CodeSpace-AntiGem-Phase18-GPL-source.zip \
  CodeSpace-AntiGem-Phase18.apk \
  ANTIGEM-PHASE18-IMPLEMENTATION-REPORT.md \
  ANTIGEM-PHASE18-TEST-REPORT.md \
  ANTIGEM-PHASE18-SECURITY-REPORT.md \
  > SHA256SUMS-ANTIGEM-PHASE18.txt
cat SHA256SUMS-ANTIGEM-PHASE18.txt
