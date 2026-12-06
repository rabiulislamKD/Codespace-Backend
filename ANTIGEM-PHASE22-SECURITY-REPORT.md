# Phase 22 — Security Report

- No external rootfs was downloaded, extracted or executed. No SELinux, Android permission or sandbox boundary was altered.
- Upstream's rootfs integrity check is shallow (size + archive magic only, `LocalEnvironmentManager.kt:1562-1591`); its extraction lacks `..`/canonical containment and uses symlink targets verbatim (`:1647-1659`, `:1225-1229`, `:1328-1331`). These are reasons **not** to adopt it, not defects introduced into CodeSpace.
- CodeSpace's existing controls remain in force: canonical workspace jail, SAF restrictions, approval-gated package installs, loopback-only bridge with dynamic auth, credential redaction, pinned bridge SHA-256.
- Phase 21 OpenCode native-auth/free-model path is untouched; no credential, provider or model change was made.
- No new dependency, remote fallback, auto-approval, privilege escalation or plaintext secret storage was introduced.
