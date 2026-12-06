#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase17
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase17.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase17-GPL-source.zip" "$HOME_DIR/"
for doc in IMPLEMENTATION-REPORT TEST-REPORT SECURITY-REPORT; do cp "$TREE/ANTIGEM-PHASE17-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase17-deliverables.sh"
for f in CodeSpace-AntiGem-Phase17.apk CodeSpace-AntiGem-Phase17-Full-Source.zip CodeSpace-AntiGem-Phase17-GPL-source.zip \
         ANTIGEM-PHASE17-IMPLEMENTATION-REPORT.md ANTIGEM-PHASE17-TEST-REPORT.md ANTIGEM-PHASE17-SECURITY-REPORT.md \
         SHA256SUMS-ANTIGEM-PHASE17.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE17.txt
