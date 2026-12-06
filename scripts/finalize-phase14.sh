#!/bin/bash
# Finalize Phase 14 deliverables after Gradle assembleDebug and GPL archive tasks succeed.
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase14
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase14.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase14-GPL-source.zip" "$HOME_DIR/"
for doc in DEVICE-TEST-REPORT CAPABILITY-PARITY-MATRIX IMPLEMENTATION-REPORT SECURITY-REPORT TEST-REPORT; do
  cp "$TREE/ANTIGEM-PHASE14-$doc.md" "$HOME_DIR/"
done
"$TREE/scripts/package-phase14-deliverables.sh"
for f in CodeSpace-AntiGem-Phase14.apk CodeSpace-AntiGem-Phase14-Full-Source.zip CodeSpace-AntiGem-Phase14-GPL-source.zip \
         ANTIGEM-PHASE14-DEVICE-TEST-REPORT.md ANTIGEM-PHASE14-CAPABILITY-PARITY-MATRIX.md \
         ANTIGEM-PHASE14-IMPLEMENTATION-REPORT.md ANTIGEM-PHASE14-SECURITY-REPORT.md \
         ANTIGEM-PHASE14-TEST-REPORT.md SHA256SUMS-ANTIGEM-PHASE14.txt; do
  cp "$HOME_DIR/$f" "$DL/"
done
cd "$DL"
sha256sum -c SHA256SUMS-ANTIGEM-PHASE14.txt
