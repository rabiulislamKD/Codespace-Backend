#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase19
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase19.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase19-GPL-source.zip" "$HOME_DIR/"
for doc in DEVICE-TEST-REPORT PORT-18764-DIAGNOSTIC RUNTIME-IDENTITY-REPORT DEV-TOOLS-TEST-REPORT \
           SECURITY-REPORT MANUAL-ACCEPTANCE-RESULTS REMAINING-ISSUES TEST-REPORT; do
  cp "$TREE/ANTIGEM-PHASE19-$doc.md" "$HOME_DIR/"
done
"$TREE/scripts/package-phase19-deliverables.sh"
for f in CodeSpace-AntiGem-Phase19.apk CodeSpace-AntiGem-Phase19-Full-Source.zip CodeSpace-AntiGem-Phase19-GPL-source.zip \
         ANTIGEM-PHASE19-DEVICE-TEST-REPORT.md ANTIGEM-PHASE19-PORT-18764-DIAGNOSTIC.md \
         ANTIGEM-PHASE19-RUNTIME-IDENTITY-REPORT.md ANTIGEM-PHASE19-DEV-TOOLS-TEST-REPORT.md \
         ANTIGEM-PHASE19-SECURITY-REPORT.md ANTIGEM-PHASE19-MANUAL-ACCEPTANCE-RESULTS.md \
         ANTIGEM-PHASE19-REMAINING-ISSUES.md ANTIGEM-PHASE19-TEST-REPORT.md \
         SHA256SUMS-ANTIGEM-PHASE19.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE19.txt
