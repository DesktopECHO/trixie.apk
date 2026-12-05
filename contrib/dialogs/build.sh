#!/bin/sh
# Builds libtrixie-dialogs.so, a GTK module that keeps a dialog from being
# drawn until it is where it stays (see trixie-dialogs.c), for
# 32-bit and 64-bit ARM containers, with the Android NDK's clang. It links no C library, so
# nothing of Android's ends up in it.
#
#   contrib/dialogs/build.sh NDK
#
# Puts it where the init component installs it from:
# app/src/main/assets/env/include/init/files/{armv7,arm64}/usr/local/lib.

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
FILES="${HERE}/../../app/src/main/assets/env/include/init/files"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

# What it takes from the program's libraries.
NEEDS="g_object_get_data g_object_ref g_object_set_data g_object_unref g_signal_add_emission_hook g_signal_lookup g_timeout_add g_type_check_instance_is_a g_type_class_ref g_value_get_object gdk_window_set_opacity gtk_widget_get_type gtk_widget_get_window gtk_window_get_type gtk_window_get_type_hint gtk_window_get_window_type"
# What it gives.
GIVES="gtk_module_init"

for arch in armv7 arm64; do
	case "${arch}" in
	armv7) target="--target=armv7a-unknown-linux-gnueabihf -marm" ;;
	arm64) target="--target=aarch64-unknown-linux-gnu" ;;
	esac
	out="${FILES}/${arch}/usr/local/lib/libtrixie-dialogs.so"
	mkdir -p "${out%/*}"
	# shellcheck disable=SC2086
	"${TOOLCHAIN}bin/clang" ${target} \
		-O2 -fPIC -shared -nostdlib -ffreestanding -fno-builtin \
		-fno-stack-protector -fvisibility=hidden -fuse-ld=lld \
		-Wall -Wextra -Werror \
		-Wl,--hash-style=both -Wl,-z,noexecstack -Wl,-soname,libtrixie-dialogs.so \
		-s -o "${out}" "${HERE}/trixie-dialogs.c"

	# No library of its own; what it takes from the program's libraries
	# and what it gives are these and no more.
	needs=$("${TOOLCHAIN}bin/llvm-nm" -D --undefined-only "${out}" | awk '{print $NF}' | sort | tr '\n' ' ')
	gives=$("${TOOLCHAIN}bin/llvm-nm" -D --defined-only "${out}" | awk '{print $NF}' | sort | tr '\n' ' ')
	if "${TOOLCHAIN}bin/llvm-readelf" -d "${out}" | grep -q NEEDED ||
	   [ "${needs}" != "${NEEDS} " ] ||
	   [ "${gives}" != "${GIVES} " ]; then
		echo "libtrixie-dialogs.so (${arch}) needs ${needs}and gives ${gives}" >&2
		exit 1
	fi
	echo "${arch}: ${gives}"
done
