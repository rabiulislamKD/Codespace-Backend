#!/usr/bin/env bash
set -euo pipefail

# Build GNU Bash against Android Bionic for the two ABIs supported by CodeSpace.
# Requires Android NDK r27+ and a supported Linux/macOS build host with make, tar and curl (GNU or BSD checksum utilities).
VERSION=5.2.37
MD5=9c28f21ff65de72ca329c1779684a972
API=${ANDROID_API_LEVEL:-26}
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/app/build/generated/bash-runtime/assets/codespace-runtime/bash"
WORK="$ROOT/app/build/tmp/bash-android"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"
[ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm" ] || { echo 'Set ANDROID_NDK_HOME to Android NDK r27 or newer.' >&2; exit 2; }
# Select an NDK host toolchain that actually exists. Recent NDKs may ship
# darwin-arm64, while older macOS NDKs use darwin-x86_64.
OS="$(uname -s)"
MACHINE="$(uname -m)"
case "$OS:$MACHINE" in
  Linux:x86_64) HOST_CANDIDATES="linux-x86_64" ;;
  Linux:aarch64|Linux:arm64) HOST_CANDIDATES="linux-aarch64 linux-x86_64" ;;
  Darwin:arm64) HOST_CANDIDATES="darwin-arm64 darwin-x86_64" ;;
  Darwin:x86_64) HOST_CANDIDATES="darwin-x86_64 darwin-arm64" ;;
  *) echo "Unsupported build host: $OS/$MACHINE" >&2; exit 2 ;;
esac
HOST_TAG=""
for candidate in $HOST_CANDIDATES; do
  if [ -d "$NDK/toolchains/llvm/prebuilt/$candidate/bin" ]; then HOST_TAG="$candidate"; break; fi
done
[ -n "$HOST_TAG" ] || { echo "No compatible NDK host toolchain found for $OS/$MACHINE." >&2; exit 2; }
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin"

# Bash's configure/make also compiles host-side generators (mkbuiltins,
# mksyntax, ...).  Those must use a compiler that runs on this build host,
# which is not the Android-target clang used for the packaged binary.
HOST_CC="${CC_FOR_BUILD:-}"
if [ -z "$HOST_CC" ]; then
  for candidate in \
    "$NDK/toolchains/llvm/prebuilt/linux-arm64/bin/clang" \
    "$NDK/toolchains/llvm/prebuilt/linux-aarch64/bin/clang" \
    "$(command -v clang 2>/dev/null || true)"
  do
    if [ -n "$candidate" ] && [ -x "$candidate" ]; then HOST_CC="$candidate"; break; fi
  done
fi
[ -n "$HOST_CC" ] || { echo 'Set CC_FOR_BUILD to a working host C compiler.' >&2; exit 2; }
export CC_FOR_BUILD="$HOST_CC"

# macOS does not ship md5sum or sha256sum by default. Prefer GNU tools,
# then use the native BSD-compatible utilities.
md5_file() {
  if command -v md5sum >/dev/null 2>&1; then md5sum "$1" | awk '{print $1}'
  elif command -v md5 >/dev/null 2>&1; then md5 -q "$1"
  else echo 'md5sum or md5 is required' >&2; return 127; fi
}
sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | awk '{print $1}'
  elif command -v shasum >/dev/null 2>&1; then shasum -a 256 "$1" | awk '{print $1}'
  else echo 'sha256sum or shasum is required' >&2; return 127; fi
}
mkdir -p "$WORK/download" "$OUT"
ARCHIVE="$WORK/download/bash-$VERSION.tar.gz"
if [ ! -f "$ARCHIVE" ] || [ "$(md5_file "$ARCHIVE")" != "$MD5" ]; then
  rm -f "$ARCHIVE" "$ARCHIVE.part"
  curl --fail --location --retry 3 "https://ftp.gnu.org/gnu/bash/bash-$VERSION.tar.gz" -o "$ARCHIVE.part"
  [ "$(md5_file "$ARCHIVE.part")" = "$MD5" ] || { echo "Bash source MD5 verification failed" >&2; exit 1; }
  mv "$ARCHIVE.part" "$ARCHIVE"
fi
for ABI in arm64-v8a x86_64; do
  case "$ABI" in
    arm64-v8a) TRIPLE=aarch64-linux-android ;;
    x86_64) TRIPLE=x86_64-linux-android ;;
  esac
  BUILD="$WORK/build-$ABI"
  SRC="$WORK/src-$ABI"
  rm -rf "$BUILD" "$SRC"
  mkdir -p "$BUILD" "$SRC"
  tar -xzf "$ARCHIVE" -C "$SRC" --strip-components=1
  export CC="$TOOLCHAIN/${TRIPLE}${API}-clang"
  export CXX="$TOOLCHAIN/${TRIPLE}${API}-clang++"
  export AR="$TOOLCHAIN/llvm-ar" RANLIB="$TOOLCHAIN/llvm-ranlib" STRIP="$TOOLCHAIN/llvm-strip"
  # Bash 5.2 contains a few legacy implicit declarations (e.g. write() in
  # lib/termcap/tparam.c).  Newer NDK Clang releases treat those as errors.
  export CFLAGS='-O2 -fPIC -fno-omit-frame-pointer -Wno-implicit-function-declaration -Wno-deprecated-non-prototype'
  export CPPFLAGS="-DANDROID -D__ANDROID_API__=$API"
  export LDFLAGS='-Wl,--build-id=none'
  (cd "$BUILD"
    "$SRC/configure" --build="$(sh "$SRC/support/config.guess")" --host="$TRIPLE" \
      --prefix=/usr --without-bash-malloc --disable-nls --disable-rpath
    make -j"${BUILD_JOBS:-2}" bash
  )
  DEST="$OUT/$ABI"
  mkdir -p "$DEST"
  cp "$BUILD/bash" "$DEST/bash"
  "$STRIP" "$DEST/bash"
  chmod 0644 "$DEST/bash"
  sha256_file "$DEST/bash" > "$DEST/bash.sha256"
  file "$DEST/bash" || true
  echo "Built Bash $VERSION for $ABI"
done
