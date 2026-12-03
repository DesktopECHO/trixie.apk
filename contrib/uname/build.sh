#!/bin/sh
# Builds libtrixie-uname.so, the uname() that a 32-bit ARM container on a
# 64-bit kernel preloads (see README.md), with the Android NDK's clang. It
# links no C library, so nothing of Android's ends up in it.
#
#   contrib/uname/build.sh NDK
#
# Puts it where the init component installs it from:
# app/src/main/assets/env/include/init/files/armv7/usr/local/lib.

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../../app/src/main/assets/env/include/init/files/armv7/usr/local/lib"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

mkdir -p "${OUT}"
"${TOOLCHAIN}bin/clang" --target=armv7a-unknown-linux-gnueabihf -marm \
	-O2 -fPIC -shared -nostdlib -ffreestanding -fno-builtin \
	-fno-stack-protector -fvisibility=hidden -fuse-ld=lld \
	-Wl,--hash-style=both -Wl,-z,noexecstack -Wl,-soname,libtrixie-uname.so \
	-s -o "${OUT}/libtrixie-uname.so" "${HERE}/trixie-uname.c"

# Nothing it needs from elsewhere, and uname is all it gives.
if "${TOOLCHAIN}bin/llvm-readelf" -d "${OUT}/libtrixie-uname.so" | grep -q NEEDED ||
   "${TOOLCHAIN}bin/llvm-nm" -D --undefined-only "${OUT}/libtrixie-uname.so" | grep -q .; then
	echo "libtrixie-uname.so needs another library" >&2
	exit 1
fi
"${TOOLCHAIN}bin/llvm-nm" -D --defined-only "${OUT}/libtrixie-uname.so"
