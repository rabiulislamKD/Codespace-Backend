#!/bin/bash
# Finalize Phase 16 deliverables after Gradle assembleDebug and GPL archive tasks succeed.
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase16
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase16.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase16-GPL-source.zip" "$HOME_DIR/"
for doc in DEVICE-ACCEPTANCE-REPORT TEST-REPORT SECURITY-REPORT CAPABILITY-PARITY-MATRIX REMAINING-ISSUES MANUAL-TEST-CHECKLIST; do
  cp "$TREE/ANTIGEM-PHASE16-$doc.md" "$HOME_DIR/"
done
"$TREE/scripts/package-phase16-deliverables.sh"
for f in CodeSpace-AntiGem-Phase16.apk CodeSpace-AntiGem-Phase16-Full-Source.zip CodeSpace-AntiGem-Phase16-GPL-source.zip \
         ANTIGEM-PHASE16-DEVICE-ACCEPTANCE-REPORT.md ANTIGEM-PHASE16-TEST-REPORT.md \
         ANTIGEM-PHASE16-SECURITY-REPORT.md ANTIGEM-PHASE16-CAPABILITY-PARITY-MATRIX.md \
         ANTIGEM-PHASE16-REMAINING-ISSUES.md ANTIGEM-PHASE16-MANUAL-TEST-CHECKLIST.md \
         SHA256SUMS-ANTIGEM-PHASE16.txt; do
  cp "$HOME_DIR/$f" "$DL/"
done
cd "$DL"
sha256sum -c SHA256SUMS-ANTIGEM-PHASE16.txt
