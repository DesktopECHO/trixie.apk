#!/bin/sh
# Builds libtrixie-pidfd.so, the pidfds that forky's systemd needs on
# kernels older than 5.3 (see trixie-pidfd.c), for 32-bit and 64-bit ARM
# containers, with the Android NDK's clang. It links no C library, so
# nothing of Android's ends up in it.
#
#   contrib/pidfd/build.sh NDK
#
# Puts it where the init component installs it from:
# app/src/main/assets/env/include/init/files/{armv7,arm64}/usr/local/lib.

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
FILES="${HERE}/../../app/src/main/assets/env/include/init/files"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

for arch in armv7 arm64; do
	case "${arch}" in
	armv7) target="--target=armv7a-unknown-linux-gnueabihf -marm" ;;
	arm64) target="--target=aarch64-unknown-linux-gnu" ;;
	esac
	out="${FILES}/${arch}/usr/local/lib/libtrixie-pidfd.so"
	mkdir -p "${out%/*}"
	# shellcheck disable=SC2086
	"${TOOLCHAIN}bin/clang" ${target} \
		-O2 -fPIC -shared -nostdlib -ffreestanding -fno-builtin \
		-fno-stack-protector -fvisibility=hidden -fuse-ld=lld \
		-Wall -Wextra -Werror \
		-Wl,--hash-style=both -Wl,-z,noexecstack -Wl,-soname,libtrixie-pidfd.so \
		-s -o "${out}" "${HERE}/trixie-pidfd.c"

	# No library of its own, dlsym() from the program's C library, and
	# syscall, pidfd_open, pidfd_send_signal, waitid, fopen and fopen64
	# are all it gives.
	if "${TOOLCHAIN}bin/llvm-readelf" -d "${out}" | grep -q NEEDED ||
	   [ "$("${TOOLCHAIN}bin/llvm-nm" -D --undefined-only "${out}" | awk '{print $NF}')" != dlsym ]; then
		echo "libtrixie-pidfd.so (${arch}) needs more than dlsym()" >&2
		exit 1
	fi
	echo "${arch}: $("${TOOLCHAIN}bin/llvm-nm" -D --defined-only "${out}" | awk '{print $NF}' | tr '\n' ' ')"
done
