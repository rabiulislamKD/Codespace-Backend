#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase18
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase18.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase18-GPL-source.zip" "$HOME_DIR/"
for doc in IMPLEMENTATION-REPORT TEST-REPORT SECURITY-REPORT; do cp "$TREE/ANTIGEM-PHASE18-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase18-deliverables.sh"
for f in CodeSpace-AntiGem-Phase18.apk CodeSpace-AntiGem-Phase18-Full-Source.zip CodeSpace-AntiGem-Phase18-GPL-source.zip \
         ANTIGEM-PHASE18-IMPLEMENTATION-REPORT.md ANTIGEM-PHASE18-TEST-REPORT.md ANTIGEM-PHASE18-SECURITY-REPORT.md \
         SHA256SUMS-ANTIGEM-PHASE18.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE18.txt
