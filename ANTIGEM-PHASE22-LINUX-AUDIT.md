# Phase 22 — AntiGem Linux Environment Source Audit

Upstream pin verified: `3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed`. No downloads, extraction or installation were performed in this phase.

## 1. What the ~400 MB download actually is

**CONFIRMED** — it is **one preconfigured Termux-based Linux userspace ZIP**, not an Ubuntu image, not proot, not a disk image, and not multiple independent downloads.

| Item | Source evidence |
| --- | --- |
| Release tag | `rootfs-v2` — `LocalEnvironmentManager.kt:75` |
| arm64 asset | `bootrapz_2026-11-19.zip` — `:76` |
| arm64 expected size | **400,054,861 bytes** — `:78` (UI label says `~350 MB`, stale) |
| x86_64 asset / size | `bootrapz_x86_64_2026-11-20.zip`, 419,473,812 bytes — `:76-80` |
| GitHub URL | `https://github.com/Santoshkurmi/antigem/releases/download/rootfs-v2/<asset>` — `:77` |
| Hugging Face mirror | `https://huggingface.co/datasets/santoshkurmi/rootfs-v2/resolve/main/bootrapz_2026-11-19.zip` — `:82-83` |
| Layout | `usr/` + `home/` extracted into app-private `files/usr` and `files/home` — `:1647-1659` |
| Package manager | Termux `apt`/`dpkg`/`pkg`; relocation hooks rewrite `com.termux` → `ai.antigem` — `TermuxRelocation.kt:7-22,225-277` |

Separate components exist but are **not** part of the 400 MB download: a bundled glibc runtime (`glibc-min-arm64.tar.xz`, ~1.2 MB), `agy_ide_bridge.xz`, and later `termux-api` installation via apt. The separate “Minimal” option is ~33 MB (`bootstrap-$arch.zip` from Termux releases). The rooted Ubuntu chroot is a **different** flow with real SHA-256 verification (`ChrootInstaller.kt:301-350`) and requires root.

## 2. Installation and integrity

- Download via OkHttp to `cacheDir/bootstrap-$arch-download.zip`, progress reported every 120 ms — `LocalEnvironmentManager.kt:746-839`.
- `validateArchiveIntegrity()` at `:1562-1591` checks only minimum size (10 MiB) plus gzip/XZ magic or `ZipFile.size() > 0`. **No SHA-256, MD5 or signature** is checked for the rootfs ZIP, despite UI text “Verified rootfs”.
- Extraction supports tar/gzip/xz/zip and symlink manifests (`:1194-1428`).
- `rootfsTarget()` strips `./`/leading `/` and maps `usr`/`home`, but has **no `..` rejection and no canonical containment check** (`:1647-1659`). Symlink target strings are used verbatim (`:1225-1229`, `:1328-1331`, `:1421`). Extraction errors are logged and skipped (`:1258-1260`, `:1382-1384`, `:1423-1425`).
- Post-install smoke test: installed size ≥5 MiB and `echo GEMINI_LOCAL_TOOLS_OK && pwd && which bash` (`:1472-1506`).
- Docs recommend ≥2 GB free space before install.

## 3. Runtime, environment and storage

- Shell profiles written to `$HOME/.bashrc`, `.profile` and `$PREFIX/etc/profile`: `PREFIX`, `HOME`, `PATH`, `TMPDIR`, `TERM=xterm-256color`, `COLORTERM`, `TERMUX_VERSION=0.118.0`, `TERMUX_MAIN_PACKAGE_NAME`, `TERMUX_APK_RELEASE=GITHUB`, `ANDROID_DATA`, `ANDROID_ROOT`, `LANG` — `:2005-2194`.
- Command execution: `ProcessBuilder(shellBinary, "-c", command)` with merged stderr, cwd `$HOME`, timeout → exit 124 — `:2196-2285`.
- Interactive terminal: Termux `TerminalSession` with shell resolution `login|bash|zsh|fish|sh` from `$PREFIX/bin` — `LocalTerminalManager.kt:188-270`.
- Storage: app-private `/data/data/<pkg>/files/{usr,home}`, download temp in `cacheDir`, persisted installed-state flag; backup/restore via `bootrapz_<timestamp>.zip` script.
- ARM64: default target ABI arm64, asset/`aarch64` mapping and `ld-linux-aarch64.so.1` glibc loader present; 32-bit explicitly unsupported.

## 4. License/redistribution

- AntiGem is GPLv3 (`LICENSE`, `README.md:494-498`); README acknowledges use of Termux bootstrap/package repositories (`README.md:279`).
- The rootfs ZIP is **not embedded**; it is fetched from GitHub/Hugging Face at install time. No rootfs-specific license manifest, notices, checksum or user license acceptance was found in source. Redistribution obligations for its constituent Termux packages are therefore not established by this repository.

## 5. Conclusion

The 400 MB artifact is a convenience snapshot of a configured Termux userspace. Its integrity verification is shallow, extraction containment is weaker than CodeSpace's existing workspace jail, and it would duplicate runtimes CodeSpace already has. Source audit result: **integration not justified**.
