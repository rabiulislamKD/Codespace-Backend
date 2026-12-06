#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase22
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase22-GPL-source.zip" "$HOME_DIR/"
for doc in LINUX-AUDIT CAPABILITY-MATRIX ARCHITECTURE-DECISION INSTALLATION-REPORT \
           SECURITY-REPORT TEST-REPORT DEVICE-CHECKLIST; do cp "$TREE/ANTIGEM-PHASE22-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase22-deliverables.sh"
for f in CodeSpace-AntiGem-Phase22-Full-Source.zip CodeSpace-AntiGem-Phase22-GPL-source.zip \
         ANTIGEM-PHASE22-LINUX-AUDIT.md ANTIGEM-PHASE22-CAPABILITY-MATRIX.md \
         ANTIGEM-PHASE22-ARCHITECTURE-DECISION.md ANTIGEM-PHASE22-INSTALLATION-REPORT.md \
         ANTIGEM-PHASE22-SECURITY-REPORT.md ANTIGEM-PHASE22-TEST-REPORT.md \
         ANTIGEM-PHASE22-DEVICE-CHECKLIST.md SHA256SUMS-ANTIGEM-PHASE22.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE22.txt
