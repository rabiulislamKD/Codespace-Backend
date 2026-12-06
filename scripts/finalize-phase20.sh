#!/bin/bash
set -euo pipefail
TREE=/data/data/com.tom.rv2ide/files/home/CodeSpace-AntiGem-Phase20
HOME_DIR=/data/data/com.tom.rv2ide/files/home
DL=/sdcard/Download
cp "$TREE/app/build/outputs/apk/debug/app-debug.apk" "$HOME_DIR/CodeSpace-AntiGem-Phase20.apk"
cp "$TREE/app/build/gpl/CodeSpace-AntiGem-Phase20-GPL-source.zip" "$HOME_DIR/"
for doc in OPENCODE-VERSION-AUDIT FREE-MODEL-DIAGNOSTIC AUTHENTICATION-REPORT AUTH-ARCHITECTURE-REPORT \
           NATIVE-AUTH-REPORT FREE-MODEL-TEST-REPORT SECURITY-REPORT IMPLEMENTATION-REPORT \
           TEST-REPORT REMAINING-ISSUES; do cp "$TREE/ANTIGEM-PHASE20-$doc.md" "$HOME_DIR/"; done
"$TREE/scripts/package-phase20-deliverables.sh"
for f in CodeSpace-AntiGem-Phase20.apk CodeSpace-AntiGem-Phase20-Full-Source.zip CodeSpace-AntiGem-Phase20-GPL-source.zip \
         ANTIGEM-PHASE20-OPENCODE-VERSION-AUDIT.md ANTIGEM-PHASE20-FREE-MODEL-DIAGNOSTIC.md \
         ANTIGEM-PHASE20-AUTHENTICATION-REPORT.md ANTIGEM-PHASE20-AUTH-ARCHITECTURE-REPORT.md \
         ANTIGEM-PHASE20-NATIVE-AUTH-REPORT.md ANTIGEM-PHASE20-FREE-MODEL-TEST-REPORT.md \
         ANTIGEM-PHASE20-SECURITY-REPORT.md ANTIGEM-PHASE20-IMPLEMENTATION-REPORT.md \
         ANTIGEM-PHASE20-TEST-REPORT.md ANTIGEM-PHASE20-REMAINING-ISSUES.md \
         SHA256SUMS-ANTIGEM-PHASE20.txt; do cp "$HOME_DIR/$f" "$DL/"; done
cd "$DL"; sha256sum -c SHA256SUMS-ANTIGEM-PHASE20.txt
