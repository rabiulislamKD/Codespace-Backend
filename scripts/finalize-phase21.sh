#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase21
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase21.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase21-GPL-source.zip" "$HOME_DIR/"
for doc in ROOT-CAUSE-REPORT AUTH-VALIDATION-REPORT REAL-INFERENCE-REPORT STREAMING-REPORT \
           SECURITY-REPORT TEST-REPORT DEVICE-CHECKLIST; do cp "$TREE/ANTIGEM-PHASE21-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase21-deliverables.sh"
for f in CodeSpace-AntiGem-Phase21.apk CodeSpace-AntiGem-Phase21-Full-Source.zip CodeSpace-AntiGem-Phase21-GPL-source.zip \
         ANTIGEM-PHASE21-ROOT-CAUSE-REPORT.md ANTIGEM-PHASE21-AUTH-VALIDATION-REPORT.md \
         ANTIGEM-PHASE21-REAL-INFERENCE-REPORT.md ANTIGEM-PHASE21-STREAMING-REPORT.md \
         ANTIGEM-PHASE21-SECURITY-REPORT.md ANTIGEM-PHASE21-TEST-REPORT.md \
         ANTIGEM-PHASE21-DEVICE-CHECKLIST.md SHA256SUMS-ANTIGEM-PHASE21.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE21.txt
