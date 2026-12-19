#!/bin/sh
# Builds FreeRDP's Android libraries for Trixie's desktop client, for
# Android 5.0 (API 21) and newer, and puts them where the app's build takes
# them from: app/src/main/jniLibs/<ABI>/.
#
#   contrib/freerdp/build.sh NDK
#
# FreeRDP's source is the git submodule FreeRDP next to this script, at the
# commit in COMMIT below (VERSION's tag); the patches here are applied to it.
# NDK is an Android NDK, r28 or newer. The build downloads OpenSSL and OpenH264 (FreeRDP's own pins) and
# needs cmake, ninja, pkg-config, perl and make.
#
# What is left out, and why:
#  - The camera channel, which needs Android 7 (API 24).
#  - AAudio, which Android 8 brought: with API 21 FreeRDP finds no AAudio and
#    plays and records sound through OpenSL ES, which every version has.
#  - FFmpeg, Opus, PNG, WebP and JPEG: xrdp sends sound as PCM and the
#    screen as H.264 or RemoteFX.
# cJSON stays: without it FreeRDP looks for another JSON library.
# H.264 is decoded by OpenH264. FreeRDP's MediaCodec decoder (the device's
# own) is experimental, and on a Snapdragon 480 it dropped every frame after
# the first resize of the desktop: the screen stayed black.

set -e

VERSION=3.33.1
COMMIT=65bcca1913a28cbdd7eb913599f692bd2b707991
API=21
ABIS="armeabi-v7a arm64-v8a"

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
SRC="${HERE}/FreeRDP"
APP=$(cd "${HERE}/../.." && pwd)/app
OUT="${APP}/src/main/jniLibs"
BUILD="${SRC}/build-trixie"

[ -e "${SRC}/.git" ] ||
	{ echo "${SRC} is empty: run git submodule update --init" >&2; exit 1; }
[ "$(git -C "${SRC}" rev-parse HEAD)" = "${COMMIT}" ] ||
	{ echo "${SRC} is not FreeRDP ${VERSION}" >&2; exit 1; }

for patch in "${HERE}"/*.patch; do
	if git -C "${SRC}" apply --check "${patch}" 2>/dev/null; then
		git -C "${SRC}" apply "${patch}"
	elif ! git -C "${SRC}" apply --check -R "${patch}" 2>/dev/null; then
		echo "${patch} does not apply" >&2
		exit 1
	fi
done

for abi in ${ABIS}; do
	echo "== ${abi}"
	deps="${SRC}/client/Android/Studio/freeRDPCore/src/main/jniLibs/${abi}"
	# pkg-config finds only the libraries built for Android here, not the
	# build machine's own.
	export PKG_CONFIG_LIBDIR="${deps}/lib/pkgconfig"
	export PKG_CONFIG_PATH=
	# A build from scratch: the dependencies install into ${deps}.
	rm -rf "${BUILD}/${abi}" "${deps}"
	cmake -G Ninja -S "${SRC}/client/Android/Studio/freeRDPCore/src/main/cpp" \
		-B "${BUILD}/${abi}" \
		-DCMAKE_TOOLCHAIN_FILE="${NDK}/build/cmake/android.toolchain.cmake" \
		-DANDROID_ABI="${abi}" \
		-DANDROID_PLATFORM="android-${API}" \
		-DANDROID_STL=c++_shared \
		-DCMAKE_BUILD_TYPE=Release \
		-DWITH_OPENSSL=ON \
		-DWITH_MEDIACODEC=OFF \
		-DWITH_OPENH264=ON \
		-DWITH_FFMPEG=OFF \
		-DWITH_OPUS=OFF \
		-DWITH_PNG=OFF \
		-DWITH_WEBP=OFF \
		-DWITH_JPEG=OFF \
		-DWITH_CJSON=ON \
		-DWITH_RDPECAM=OFF
	cmake --build "${BUILD}/${abi}"

	# FreeRDP installs its libraries and the ones it depends on in its
	# source tree; the app needs those, OpenSSL's and the C++ runtime. Not
	# OpenSSL's legacy provider (legacy.so): FreeRDP has its own RC4, MD4
	# and MD5.
	mkdir -p "${OUT}/${abi}"
	rm -f "${OUT}/${abi}"/*.so
	cp "${BUILD}/${abi}/libfreerdp-android.so" "${OUT}/${abi}/"
	for lib in "${deps}"/lib*.so; do
		cp "${lib}" "${OUT}/${abi}/"
	done
	case "${abi}" in
	arm64-v8a) triple=aarch64-linux-android ;;
	armeabi-v7a) triple=arm-linux-androideabi ;;
	esac
	cp "${NDK}"/toolchains/llvm/prebuilt/*/sysroot/usr/lib/${triple}/libc++_shared.so "${OUT}/${abi}/"
	"${NDK}"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded "${OUT}/${abi}"/*.so

	# OpenSSL's libraries get names of their own, in their files and in every
	# library that asks for them. Android 5 has an old OpenSSL of its own in
	# every app's process as libcrypto.so and libssl.so, and its linker gives
	# that one to whoever asks for those names: the client then stopped the
	# app with 'cannot locate symbol "EVP_MAC_fetch"'. The new names are as
	# long as the old ones, so they are written over them in place.
	perl -0pi -e 's/libcrypto\.so\0/libcrypt3.so\0/g; s/libssl\.so\0/libss3.so\0/g' "${OUT}/${abi}"/*.so
	mv "${OUT}/${abi}/libcrypto.so" "${OUT}/${abi}/libcrypt3.so"
	mv "${OUT}/${abi}/libssl.so" "${OUT}/${abi}/libss3.so"
done
ls -l "${OUT}"/*
