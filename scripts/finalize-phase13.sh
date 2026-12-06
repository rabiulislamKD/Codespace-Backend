#!/bin/bash
# Finalize Phase 13 deliverables after Gradle assembleDebug and GPL archive tasks succeed.
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase13
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase13.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase13-GPL-source.zip" "$HOME_DIR/"
for doc in CAPABILITY-PARITY-MATRIX IMPLEMENTATION-REPORT TEST-REPORT DEVICE-TEST-CHECKLIST; do
  cp "$TREE/ANTIGEM-PHASE13-$doc.md" "$HOME_DIR/"
done
"$TREE/scripts/package-phase13-deliverables.sh"
for f in CodeSpace-AntiGem-Phase13.apk CodeSpace-AntiGem-Phase13-Full-Source.zip CodeSpace-AntiGem-Phase13-GPL-source.zip \
         ANTIGEM-PHASE13-CAPABILITY-PARITY-MATRIX.md ANTIGEM-PHASE13-IMPLEMENTATION-REPORT.md \
         ANTIGEM-PHASE13-TEST-REPORT.md ANTIGEM-PHASE13-DEVICE-TEST-CHECKLIST.md SHA256SUMS-ANTIGEM-PHASE13.txt; do
  cp "$HOME_DIR/$f" "$DL/"
done
cd "$DL"
sha256sum -c SHA256SUMS-ANTIGEM-PHASE13.txt
