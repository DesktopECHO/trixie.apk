#!/bin/sh
# Builds libtrixie-settings.so, which has Xfce's Settings window list its
# items in one column, with larger icons (see trixie-settings.c), for
# 32-bit and 64-bit ARM containers, with the Android NDK's clang. It links no C library, so
# nothing of Android's ends up in it.
#
#   contrib/settings/build.sh NDK
#
# Puts it where the init component installs it from:
# app/src/main/assets/env/include/init/files/{armv7,arm64}/usr/local/lib.

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
FILES="${HERE}/../../app/src/main/assets/env/include/init/files"
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)

# What it takes from the program's libraries.
NEEDS="g_idle_add g_list_free g_object_add_weak_pointer g_object_new g_object_ref g_object_ref_sink g_object_set g_object_unref g_signal_connect_data g_timeout_add gdk_screen_get_default gdk_screen_get_height gdk_screen_get_width getenv gtk_box_reorder_child gtk_button_box_get_child_secondary gtk_button_box_set_child_secondary gtk_cell_renderer_pixbuf_get_type gtk_cell_renderer_text_get_type gtk_container_get_children gtk_css_provider_load_from_data gtk_css_provider_new gtk_dialog_get_action_area gtk_icon_size_register gtk_scrolled_window_get_type gtk_style_context_add_provider_for_screen gtk_widget_get_ancestor gtk_widget_get_preferred_size gtk_widget_get_toplevel gtk_widget_queue_resize gtk_widget_set_name gtk_widget_set_size_request setenv unsetenv"
# What it gives.
GIVES="exo_icon_view_set_item_width gtk_cell_renderer_pixbuf_new gtk_cell_renderer_text_new"

for arch in armv7 arm64; do
	case "${arch}" in
	armv7) target="--target=armv7a-unknown-linux-gnueabihf -marm" ;;
	arm64) target="--target=aarch64-unknown-linux-gnu" ;;
	esac
	out="${FILES}/${arch}/usr/local/lib/libtrixie-settings.so"
	mkdir -p "${out%/*}"
	# shellcheck disable=SC2086
	"${TOOLCHAIN}bin/clang" ${target} \
		-O2 -fPIC -shared -nostdlib -ffreestanding -fno-builtin \
		-fno-stack-protector -fvisibility=hidden -fuse-ld=lld \
		-Wall -Wextra -Werror \
		-Wl,--hash-style=both -Wl,-z,noexecstack -Wl,-soname,libtrixie-settings.so \
		-s -o "${out}" "${HERE}/trixie-settings.c"

	# No library of its own; what it takes from the program's libraries
	# and what it gives are these and no more.
	needs=$("${TOOLCHAIN}bin/llvm-nm" -D --undefined-only "${out}" | awk '{print $NF}' | sort | tr '\n' ' ')
	gives=$("${TOOLCHAIN}bin/llvm-nm" -D --defined-only "${out}" | awk '{print $NF}' | sort | tr '\n' ' ')
	if "${TOOLCHAIN}bin/llvm-readelf" -d "${out}" | grep -q NEEDED ||
	   [ "${needs}" != "${NEEDS} " ] ||
	   [ "${gives}" != "${GIVES} " ]; then
		echo "libtrixie-settings.so (${arch}) needs ${needs}and gives ${gives}" >&2
		exit 1
	fi
	echo "${arch}: ${gives}"
done
