#!/bin/sh
# Builds Trixie.apk's BusyBox from source: a static program for Android 5.0
# (API 21) and newer, for armeabi-v7a and arm64-v8a, with the applets and
# options of busybox.config.
#
#   contrib/busybox/build.sh NDK [WORK]
#
# NDK is an Android NDK, r28 or newer; WORK (default ./build-busybox) holds
# the download and the builds. The source is checked against the SHA-256
# busybox.net publishes. Puts the programs in app/src/main/assets/bin.
# Needs curl, make, bzip2 and a C compiler for the build machine.
#
# BusyBox is linked with the NDK's libc.a, which is all of current bionic;
# bionic's headers for API 21 leave out some of what is in it, and bionic
# lacks a little of what BusyBox expects from glibc: compat/android-compat.h,
# included in every file, and patches/ make up for both.

set -e

API=21
VERSION=1.38.0
SHA256=34f9ea6ff8636f2c9241153b9114eefa9e65674a45318ae1ef95bb5f31c53bb2

NDK=$(cd "${1:?Android NDK}" && pwd)
WORK=$(mkdir -p "${2:-build-busybox}" && cd "${2:-build-busybox}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
ASSETS=$(cd "${HERE}/../../app/src/main/assets" && pwd)
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)
JOBS=$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)
export PATH="${TOOLCHAIN}bin:${PATH}"

sha256() {
	if command -v sha256sum >/dev/null 2>&1; then
		sha256sum "$1" | cut -d' ' -f1
	else
		shasum -a 256 "$1" | cut -d' ' -f1
	fi
}

tarball="${WORK}/busybox-${VERSION}.tar.bz2"
if [ ! -f "${tarball}" ]; then
	curl -fsSL -o "${tarball}.part" "https://busybox.net/downloads/busybox-${VERSION}.tar.bz2"
	mv "${tarball}.part" "${tarball}"
fi
if [ "$(sha256 "${tarball}")" != "${SHA256}" ]; then
	echo "busybox-${VERSION}.tar.bz2 does not match its SHA-256" >&2
	exit 1
fi

# glibc keeps the resolver in libresolv, which BusyBox links with; bionic
# has it in libc: an empty archive stands in for it.
mkdir -p "${WORK}/stub"
rm -f "${WORK}/stub/libresolv.a"
llvm-ar rc "${WORK}/stub/libresolv.a"

# Trixie.apk's names for the ABIs (assets/bin/<name>) and the compilers'.
for abi in arm64 arm; do
	case "${abi}" in
	arm64) bin=arm_64 clang=aarch64-linux-android ;;
	arm) bin=arm clang=armv7a-linux-androideabi ;;
	esac
	echo "== ${abi}"
	src="${WORK}/${abi}/busybox-${VERSION}"
	rm -rf "${WORK}/${abi}"
	mkdir -p "${WORK}/${abi}"
	tar -xjf "${tarball}" -C "${WORK}/${abi}"
	for patch in "${HERE}"/patches/*.patch; do
		(cd "${src}" && patch -p1 -s < "${patch}")
	done
	sed -e "s|^CONFIG_EXTRA_CFLAGS=.*|CONFIG_EXTRA_CFLAGS=\"-DANDROID -D__ANDROID__ -I${HERE}/compat -include ${HERE}/compat/android-compat.h\"|" \
		-e "s|^CONFIG_EXTRA_LDFLAGS=.*|CONFIG_EXTRA_LDFLAGS=\"-static -L${WORK}/stub\"|" \
		"${HERE}/busybox.config" > "${src}/.config"
	make -C "${src}" HOSTCC=cc oldconfig </dev/null >/dev/null
	make -C "${src}" -j"${JOBS}" HOSTCC=cc CC="${clang}${API}-clang" AR=llvm-ar \
		NM=llvm-nm STRIP=llvm-strip OBJCOPY=llvm-objcopy OBJDUMP=llvm-objdump \
		>/dev/null
	mkdir -p "${ASSETS}/bin/${bin}"
	cp "${src}/busybox" "${ASSETS}/bin/${bin}/busybox"
done
ls -l "${ASSETS}"/bin/*/busybox
