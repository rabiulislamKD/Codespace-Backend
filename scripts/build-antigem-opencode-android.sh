#!/usr/bin/env bash
# Reproducible build of the bundled AntiGem OpenCode bridge for Android ARM64.
# Pinned upstream: Santoshkurmi/antigem @ 3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed
# Go: 1.26.5 linux/arm64 (required by agy_ide_bridge/go.mod)
set -euo pipefail

PROJECT_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${TMPDIR:-/tmp}/codespace-antigem-build"
UPSTREAM_COMMIT='3cd7110bc25ecb3e7479f7f17800de6fc9cf0eed'
UPSTREAM_TARBALL_SHA256='a7b4ad8baf6b7f31d271e6f83c9e7dab7e5873a7b42155ad665936d63f349985'
GO_TARBALL_SHA256='fe4789e92b1f33358680864bbe8704289e7bb5fc207d80623c308935bd696d49'
EXPECTED_BINARY_SHA256='1729db4afb39247c9d37010bba5df7398d183c092b4bd7d09036ba24f1ed9014'

mkdir -p "$WORK"
cd "$WORK"

if [ ! -f "antigem-${UPSTREAM_COMMIT}.tar.gz" ]; then
  curl -L --fail --silent --show-error \
    "https://github.com/Santoshkurmi/antigem/archive/${UPSTREAM_COMMIT}.tar.gz" \
    -o "antigem-${UPSTREAM_COMMIT}.tar.gz"
fi
echo "$UPSTREAM_TARBALL_SHA256  antigem-${UPSTREAM_COMMIT}.tar.gz" | sha256sum -c -
rm -rf "antigem-${UPSTREAM_COMMIT}"
tar -xzf "antigem-${UPSTREAM_COMMIT}.tar.gz"
UPSTREAM="$WORK/antigem-${UPSTREAM_COMMIT}"

if [ ! -f go1.26.5.linux-arm64.tar.gz ]; then
  curl -L --fail --silent --show-error \
    'https://go.dev/dl/go1.26.5.linux-arm64.tar.gz' -o go1.26.5.linux-arm64.tar.gz
fi
echo "$GO_TARBALL_SHA256  go1.26.5.linux-arm64.tar.gz" | sha256sum -c -
rm -rf go1.26.5
mkdir -p go1.26.5
tar -xzf go1.26.5.linux-arm64.tar.gz -C go1.26.5 --strip-components=1

# Android's seccomp filter rejects faccessat2(2). Go 1.26's toolchain calls it from
# syscall.Faccessat with AT_EACCESS. Replace the branch with the legacy faccessat
# call (identical arguments) in the local toolchain only. This does not alter the
# upstream bridge source or the resulting program's API.
NM="$(command -v llvm-nm || true)"
if [ -n "$NM" ]; then
  patch_go_binary() {
    local f="$1"
    local addr
    addr="$($NM -n "$f" 2>/dev/null | awk '$3=="syscall.Faccessat"{print "0x"$1; exit}')"
    [ -n "$addr" ] || return 0
    node - "$f" "$addr" <<'NODE'
const fs = require('fs');
const f = process.argv[2], va = parseInt(process.argv[3], 16);
const b = fs.readFileSync(f);
const off = va - 0x10000 + 0x20; // first LOAD segment maps vaddr 0x10000 to offset 0
if (off < 0 || off + 4 > b.length) process.exit(0);
if (b.subarray(off, off + 4).toString('hex') === '241600b4') {
  b.writeUInt32LE(0x140000b1, off); // cbz x4 -> b legacy-faccessat
  fs.writeFileSync(f, b);
}
NODE
  }
  patch_go_binary "$WORK/go1.26.5/bin/go"
  for f in "$WORK"/go1.26.5/pkg/tool/linux_arm64/*; do [ -f "$f" ] && patch_go_binary "$f"; done
fi

# Build a local file proxy: this Android shell has no writable /etc/resolv.conf,
# but curl resolves DNS through the platform resolver.
PROXY="$WORK/goproxy"
MODCACHE="$WORK/gomodcache"
rm -rf "$PROXY" "$MODCACHE"
mkdir -p "$PROXY" "$MODCACHE"
cd "$UPSTREAM/agy_ide_bridge"
awk '{print $1" "$2}' go.sum | grep -v '/go.mod$' | sort -u | while read -r mod ver; do
  esc="$(printf '%s' "$mod" | sed 's/\([A-Z]\)/!\L\1/g')"
  dir="$PROXY/$esc/@v"
  mkdir -p "$dir"
  for ext in info mod zip; do
    [ -f "$dir/$ver.$ext" ] || curl -L --fail --silent --show-error \
      "https://proxy.golang.org/$esc/@v/$ver.$ext" -o "$dir/$ver.$ext"
  done
done

cp "$UPSTREAM/version.json" "$UPSTREAM/agy_ide_bridge/pkg/buildinfo/version.json"
OUT="$PROJECT_ROOT/app/src/main/assets/antigem-opencode/libcodespace_opencode_bridge.so"
mkdir -p "$(dirname "$OUT")"
env -i HOME="${HOME:-$PROJECT_ROOT}" TMPDIR="$WORK" \
  GOROOT="$WORK/go1.26.5" GOPATH="$WORK/gopath" GOMODCACHE="$MODCACHE" GOCACHE="$WORK/gocache" \
  PATH=/bin CGO_ENABLED=0 GOOS=android GOARCH=arm64 \
  GOPROXY="file://$PROXY" GOSUMDB=off \
  "$WORK/go1.26.5/bin/go" build -trimpath -ldflags='-s -w' -o "$OUT" .

echo "$EXPECTED_BINARY_SHA256  $OUT" | sha256sum -c -
echo "Built and verified $OUT"
