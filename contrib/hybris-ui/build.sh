#!/bin/sh
# Builds libui_compat_layer.so, through which libhybris in the container
# allocates a window's buffers (see trixie-ui-compat.c and README.md), for
# Android 8.0 (API 26) and newer, with the Android NDK's clang.
#
#   contrib/hybris-ui/build.sh NDK
#
# Puts it where the app's build takes it from: app/src/main/assets/bin/<arch>/.

set -e

API=26

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../../app/src/main/assets/bin"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

for arch in arm arm_64; do
	case "${arch}" in
	arm) target="armv7a-linux-androideabi${API}" ;;
	arm_64) target="aarch64-linux-android${API}" ;;
	esac
	mkdir -p "${OUT}/${arch}"
	"${TOOLCHAIN}bin/clang" --target="${target}" \
		-O2 -fPIC -shared \
		-Wall -Wextra -Werror \
		-Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -Wl,--build-id=none \
		-Wl,-soname,libui_compat_layer.so \
		-o "${OUT}/${arch}/libui_compat_layer.so" \
		"${HERE}/trixie-ui-compat.c" -lnativewindow -llog
	"${TOOLCHAIN}bin/llvm-strip" --strip-unneeded "${OUT}/${arch}/libui_compat_layer.so"
	echo "${OUT}/${arch}/libui_compat_layer.so"
done

# A 64-bit Android also runs 32-bit containers, whose libhybris loads
# Android's 32-bit libraries: the app carries the 32-bit build for them
# under another name, as its 64-bit files replace the 32-bit ones of the
# same name when it unpacks them (core/gpu picks it).
cp "${OUT}/arm/libui_compat_layer.so" "${OUT}/arm_64/libui_compat_layer32.so"
echo "${OUT}/arm_64/libui_compat_layer32.so"
