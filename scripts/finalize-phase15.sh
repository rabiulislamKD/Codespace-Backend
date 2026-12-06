#!/bin/bash
# Finalize Phase 15 deliverables after Gradle assembleDebug and GPL archive tasks succeed.
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase15
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase15.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase15-GPL-source.zip" "$HOME_DIR/"
for doc in APP-INTEGRATION-REPORT DEVICE-TEST-REPORT CAPABILITY-PARITY-MATRIX SECURITY-REPORT TEST-REPORT MANUAL-ACCEPTANCE-CHECKLIST; do
  cp "$TREE/ANTIGEM-PHASE15-$doc.md" "$HOME_DIR/"
done
"$TREE/scripts/package-phase15-deliverables.sh"
for f in CodeSpace-AntiGem-Phase15.apk CodeSpace-AntiGem-Phase15-Full-Source.zip CodeSpace-AntiGem-Phase15-GPL-source.zip \
         ANTIGEM-PHASE15-APP-INTEGRATION-REPORT.md ANTIGEM-PHASE15-DEVICE-TEST-REPORT.md \
         ANTIGEM-PHASE15-CAPABILITY-PARITY-MATRIX.md ANTIGEM-PHASE15-SECURITY-REPORT.md \
         ANTIGEM-PHASE15-TEST-REPORT.md ANTIGEM-PHASE15-MANUAL-ACCEPTANCE-CHECKLIST.md \
         SHA256SUMS-ANTIGEM-PHASE15.txt; do
  cp "$HOME_DIR/$f" "$DL/"
done
cd "$DL"
sha256sum -c SHA256SUMS-ANTIGEM-PHASE15.txt
