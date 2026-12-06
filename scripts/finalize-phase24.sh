#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase24
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase24.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase24-GPL-source.zip" "$HOME_DIR/"
for doc in APP-AUDIT CHAT-EXECUTION-REPORT PERMISSION-REPORT STREAMING-REPORT CANCELLATION-REPORT \
           SESSION-ISOLATION-REPORT SAF-REPORT RESTART-RECOVERY-REPORT DEVICE-TEST-RECORD TEST-REPORT; do cp "$TREE/ANTIGEM-PHASE24-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase24-deliverables.sh"
for f in CodeSpace-AntiGem-Phase24.apk CodeSpace-AntiGem-Phase24-Full-Source.zip CodeSpace-AntiGem-Phase24-GPL-source.zip \
         ANTIGEM-PHASE24-APP-AUDIT.md ANTIGEM-PHASE24-CHAT-EXECUTION-REPORT.md ANTIGEM-PHASE24-PERMISSION-REPORT.md \
         ANTIGEM-PHASE24-STREAMING-REPORT.md ANTIGEM-PHASE24-CANCELLATION-REPORT.md \
         ANTIGEM-PHASE24-SESSION-ISOLATION-REPORT.md ANTIGEM-PHASE24-SAF-REPORT.md \
         ANTIGEM-PHASE24-RESTART-RECOVERY-REPORT.md ANTIGEM-PHASE24-DEVICE-TEST-RECORD.md \
         ANTIGEM-PHASE24-TEST-REPORT.md SHA256SUMS-ANTIGEM-PHASE24.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE24.txt
