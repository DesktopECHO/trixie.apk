#!/bin/sh
# Builds trixie-lan, which lets the container's programs use the local
# network on Android 17 and newer (see trixie-lan.c): a static program for
# Android 5.0 (API 21) and newer, with the Android NDK's clang.
#
#   contrib/lan/build.sh NDK
#
# Puts it where the app's build takes it from: app/src/main/assets/bin/<arch>/.

set -e

API=21

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../../app/src/main/assets/bin"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

for bin in arm arm_64; do
	case "${bin}" in
	arm) target="armv7a-linux-androideabi${API}" ;;
	arm_64) target="aarch64-linux-android${API}" ;;
	esac
	mkdir -p "${OUT}/${bin}"
	"${TOOLCHAIN}bin/clang" --target="${target}" \
		-O2 -static -Wall -Wextra -Werror \
		-Wl,-z,noexecstack -Wl,--build-id=none \
		-s -o "${OUT}/${bin}/trixie-lan" "${HERE}/trixie-lan.c"
	echo "${bin}: $(wc -c < "${OUT}/${bin}/trixie-lan") bytes"
done
