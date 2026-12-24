#!/bin/sh
# Builds trixie-h264, which encodes the desktop's frames for computers that
# connect with the device's own H.264 encoder (see README.md), for Android
# 5.0 (API 21) and newer, with the Android NDK's clang.
#
#   contrib/h264/build.sh NDK
#
# Puts it where the app's build takes it from: app/src/main/assets/bin/arm
# and arm_64.

set -e

API=21

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../../app/src/main/assets/bin"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

for dir in arm arm_64; do
	case "${dir}" in
	arm) target="armv7a-linux-androideabi${API}" ;;
	arm_64) target="aarch64-linux-android${API}" ;;
	esac
	mkdir -p "${OUT}/${dir}"
	"${TOOLCHAIN}bin/clang" --target="${target}" \
		-O2 -fPIE -pie -Wall -Wextra -Werror \
		-Wl,-z,noexecstack -Wl,-z,max-page-size=16384 -Wl,--build-id=none \
		-s -o "${OUT}/${dir}/trixie-h264" "${HERE}/trixie-h264.c" \
		-lmediandk -ldl
	echo "${dir}: $(ls -l "${OUT}/${dir}/trixie-h264" | awk '{print $5}') bytes"
done
