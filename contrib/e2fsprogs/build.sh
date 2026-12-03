#!/bin/sh
# Builds Trixie.apk's mke2fs and e2fsck from source: static programs for
# Android 5.0 (API 21) and newer, for armeabi-v7a and arm64-v8a.
#
#   contrib/e2fsprogs/build.sh NDK [WORK]
#
# NDK is an Android NDK, r28 or newer; WORK (default ./build-e2fsprogs)
# holds the download and the builds. The source is checked against the
# SHA-256 kernel.org publishes. Puts the programs in app/src/main/assets/bin.
# Needs curl, make, gzip and a C compiler for the build machine.

set -e

API=21
VERSION=1.47.4
SHA256=da274408bebbfd13a5a2fc3cfc66e3ffff17c48534673aa67f88d49b99123b96

NDK=$(cd "${1:?Android NDK}" && pwd)
WORK=$(mkdir -p "${2:-build-e2fsprogs}" && cd "${2:-build-e2fsprogs}" && pwd)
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

tarball="${WORK}/e2fsprogs-${VERSION}.tar.gz"
if [ ! -f "${tarball}" ]; then
	curl -fsSL -o "${tarball}.part" \
		"https://www.kernel.org/pub/linux/kernel/people/tytso/e2fsprogs/v${VERSION}/e2fsprogs-${VERSION}.tar.gz"
	mv "${tarball}.part" "${tarball}"
fi
if [ "$(sha256 "${tarball}")" != "${SHA256}" ]; then
	echo "e2fsprogs-${VERSION}.tar.gz does not match its SHA-256" >&2
	exit 1
fi

# Trixie.apk's names for the ABIs (assets/bin/<name>) and the compilers'.
for abi in arm64 arm; do
	case "${abi}" in
	arm64) bin=arm_64 host=aarch64-linux-android ;;
	arm) bin=arm host=armv7a-linux-androideabi ;;
	esac
	echo "== ${abi}"
	src="${WORK}/${abi}/e2fsprogs-${VERSION}"
	rm -rf "${WORK}/${abi}"
	mkdir -p "${WORK}/${abi}"
	tar -xzf "${tarball}" -C "${WORK}/${abi}"
	for patch in "${HERE}"/patches/*.patch; do
		(cd "${src}" && patch -p1 -s < "${patch}")
	done
	# mke2fs.conf and e2fsck.conf are looked for in the app's files/etc,
	# which has neither: Android's own /etc/mke2fs.conf is not for us, and
	# the programs use their built-in settings (patches/0001).
	#
	# configure looks for functions by linking with libc.a, which has all of
	# current bionic, but bionic's headers for API 21 do not declare the
	# ones added after it: e2fsprogs does without them, but for hasmntopt,
	# which compat/android-compat.h declares.
	(
		cd "${src}"
		./configure --host="${host}" \
			--sysconfdir=/data/data/com.desktopecho.trixie/files/etc \
			ac_cv_func_futimes=no ac_cv_func_getentropy=no \
			ac_cv_func_getrandom=no ac_cv_func_mempcpy=no \
			ac_cv_func_qsort_r=no ac_cv_func_sync_file_range=no \
			CC="${host}${API}-clang" AR=llvm-ar RANLIB=llvm-ranlib \
			STRIP=llvm-strip CFLAGS="-Os -include ${HERE}/compat/android-compat.h" LDFLAGS="-static" \
			--disable-nls --disable-fuse2fs --disable-debugfs \
			--disable-imager --disable-resizer --disable-defrag \
			--disable-uuidd --disable-tdb --disable-backtrace \
			--disable-e2initrd-helper --disable-elf-shlibs \
			--enable-libuuid --enable-libblkid \
			--without-libarchive --without-udev-rules-dir \
			--without-crond-dir --without-systemd-unit-dir \
			>/dev/null
		make -j"${JOBS}" libs >/dev/null
		make -j"${JOBS}" -C misc mke2fs >/dev/null
		make -j"${JOBS}" -C e2fsck e2fsck >/dev/null
	)
	mkdir -p "${ASSETS}/bin/${bin}"
	llvm-strip -o "${ASSETS}/bin/${bin}/mke2fs" "${src}/misc/mke2fs"
	llvm-strip -o "${ASSETS}/bin/${bin}/e2fsck" "${src}/e2fsck/e2fsck"
done
ls -l "${ASSETS}"/bin/*/mke2fs "${ASSETS}"/bin/*/e2fsck
