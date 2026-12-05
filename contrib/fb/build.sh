#!/bin/sh
# Builds libtrixie-fb.so, which draws the desktop's picture from memory it
# shares with the container (see trixie-fb.c), for Android 5.0 (API 21) and
# newer, with the Android NDK's clang.
#
#   contrib/fb/build.sh NDK
#
# Puts it where the app's build takes it from: app/src/main/jniLibs/<ABI>/.
# contrib/freerdp/build.sh empties those folders, so this runs after it.

set -e

API=21

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../../app/src/main/jniLibs"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

for abi in armeabi-v7a arm64-v8a; do
	case "${abi}" in
	armeabi-v7a) target="armv7a-linux-androideabi${API}" ;;
	arm64-v8a) target="aarch64-linux-android${API}" ;;
	esac
	mkdir -p "${OUT}/${abi}"
	"${TOOLCHAIN}bin/clang" --target="${target}" \
		-O2 -fPIC -shared -fvisibility=hidden \
		-Wall -Wextra -Werror \
		-Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -Wl,--build-id=none \
		-Wl,-soname,libtrixie-fb.so \
		-s -o "${OUT}/${abi}/libtrixie-fb.so" "${HERE}/trixie-fb.c" \
		-landroid -llog
	echo "${abi}: $("${TOOLCHAIN}bin/llvm-nm" -D --defined-only "${OUT}/${abi}/libtrixie-fb.so" | awk '{print $NF}' | tr '\n' ' ')"
done
