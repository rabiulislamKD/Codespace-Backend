#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase23
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase23.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase23-GPL-source.zip" "$HOME_DIR/"
for doc in ARCHITECTURE-AUDIT RUNTIME-MATRIX EXECUTION-REPORT FILESYSTEM-REPORT PROCESS-REPORT \
           SECURITY-REPORT APP-VALIDATION-REPORT TEST-REPORT DEVICE-CHECKLIST; do cp "$TREE/ANTIGEM-PHASE23-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase23-deliverables.sh"
for f in CodeSpace-AntiGem-Phase23.apk CodeSpace-AntiGem-Phase23-Full-Source.zip CodeSpace-AntiGem-Phase23-GPL-source.zip \
         ANTIGEM-PHASE23-ARCHITECTURE-AUDIT.md ANTIGEM-PHASE23-RUNTIME-MATRIX.md \
         ANTIGEM-PHASE23-EXECUTION-REPORT.md ANTIGEM-PHASE23-FILESYSTEM-REPORT.md \
         ANTIGEM-PHASE23-PROCESS-REPORT.md ANTIGEM-PHASE23-SECURITY-REPORT.md \
         ANTIGEM-PHASE23-APP-VALIDATION-REPORT.md ANTIGEM-PHASE23-TEST-REPORT.md \
         ANTIGEM-PHASE23-DEVICE-CHECKLIST.md SHA256SUMS-ANTIGEM-PHASE23.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE23.txt
