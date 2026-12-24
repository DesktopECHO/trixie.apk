#!/bin/sh
# Builds every program and library Trixie.apk carries, from source, into the
# places the app's build takes them from. The repository carries none of them:
# run this once after cloning, and again after changing one of the builds,
# before building the APK.
#
#   contrib/build-all.sh NDK [WORK]
#
# NDK is an Android NDK, r28 or newer (F-Droid builds with r28c).
# WORK (default ./build-contrib) holds the downloads and builds. FreeRDP is a
# git submodule (contrib/freerdp/FreeRDP): git submodule update --init.
#
# Needs: curl, ar, git, make, gcc or another C compiler for the build machine,
# perl, bzip2, xz, patch, cmake, meson, ninja, pkg-config, Python 3, and Go
# 1.24.3 or newer for initd. Each build checks its sources against fixed
# SHA-256 sums. The README of each part in contrib/ says what it builds.
# The libraries for the container's programs, built last, need Debian 13's
# gcc-aarch64-linux-gnu and gcc-arm-linux-gnueabihf (contrib/libs/build.sh
# says how to build them in a container on another system).
#
# What the Debian image carries is built apart, when the image is made:
# contrib/shm/build.sh, contrib/getentropy/build.sh, contrib/scrcpy/build.sh
# and contrib/resources/build.sh (see contrib/image).

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
WORK=$(mkdir -p "${2:-build-contrib}" && cd "${2:-build-contrib}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)

step() {
	echo
	echo "==== $1"
}

step "The container's init system (contrib/trixie-init, tools/initd)"
"${HERE}/trixie-init/build.sh"
step "trixie-chromium-link (tools/chromium-link)"
"${HERE}/../tools/chromium-link/build.sh"
step "BusyBox (contrib/busybox)"
"${HERE}/busybox/build.sh" "${NDK}" "${WORK}/busybox"
step "curl (contrib/curl)"
"${HERE}/curl/build.sh" "${NDK}" "${WORK}/curl"
step "The local network on Android 17 (contrib/lan)"
"${HERE}/lan/build.sh" "${NDK}"
step "e2fsprogs (contrib/e2fsprogs)"
"${HERE}/e2fsprogs/build.sh" "${NDK}" "${WORK}/e2fsprogs"
step "H.264 from the device's encoder (contrib/h264)"
"${HERE}/h264/build.sh" "${NDK}"
step "virglrenderer (contrib/virglrenderer)"
"${HERE}/virglrenderer/build.sh" "${NDK}" "${WORK}/virglrenderer"
step "FreeRDP (contrib/freerdp)"
"${HERE}/freerdp/build.sh" "${NDK}"
step "The desktop's picture through shared memory (contrib/fb)"
"${HERE}/fb/build.sh" "${NDK}"
step "libhybris's window buffers (contrib/hybris-ui)"
"${HERE}/hybris-ui/build.sh" "${NDK}"
step "Trixie's libraries for the container (contrib/libs)"
"${HERE}/libs/build.sh"

echo
echo "All built. Now build the APK, for example: ./gradlew assembleRelease"
