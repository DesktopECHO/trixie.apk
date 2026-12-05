#!/bin/sh
# Builds every program and library Trixie.apk carries for the Android side,
# from source, into the places the app's build takes them from. The
# repository carries none of them: run this once after cloning, and again
# after changing one of the builds, before building the APK.
#
#   contrib/build-all.sh NDK FREERDP_SOURCE [WORK]
#
# NDK is an Android NDK, r28 or newer (F-Droid builds with r28c).
# FREERDP_SOURCE is a git checkout of FreeRDP (contrib/freerdp/build.sh says
# which tag). WORK (default ./build-contrib) holds the downloads and builds.
#
# Needs: curl, git, make, gcc or another C compiler for the build machine,
# perl, bzip2, xz, patch, cmake, meson, ninja, pkg-config, Python 3, and Go
# 1.24.3 or newer for initd. Each build checks its sources against fixed
# SHA-256 sums. The README of each part in contrib/ says what it builds.

set -e

NDK=$(cd "${1:?Android NDK}" && pwd)
FREERDP=$(cd "${2:?FreeRDP source}" && pwd)
WORK=$(mkdir -p "${3:-build-contrib}" && cd "${3:-build-contrib}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)

step() {
	echo
	echo "==== $1"
}

step "initd and systemctl (tools/initd)"
"${HERE}/../tools/initd/build.sh"
step "BusyBox (contrib/busybox)"
"${HERE}/busybox/build.sh" "${NDK}" "${WORK}/busybox"
step "curl (contrib/curl)"
"${HERE}/curl/build.sh" "${NDK}" "${WORK}/curl"
step "e2fsprogs (contrib/e2fsprogs)"
"${HERE}/e2fsprogs/build.sh" "${NDK}" "${WORK}/e2fsprogs"
step "uname for 32-bit containers (contrib/uname)"
"${HERE}/uname/build.sh" "${NDK}"
step "statx with the mount ID for old kernels (contrib/statx)"
"${HERE}/statx/build.sh" "${NDK}"
step "pidfds for old kernels (contrib/pidfd)"
"${HERE}/pidfd/build.sh" "${NDK}"
step "Xfce's Settings window as a list (contrib/settings)"
"${HERE}/settings/build.sh" "${NDK}"

step "Dialogs not drawn until they are placed (contrib/dialogs)"
"${HERE}/dialogs/build.sh" "${NDK}"
step "virglrenderer (contrib/virglrenderer)"
"${HERE}/virglrenderer/build.sh" "${NDK}" "${WORK}/virglrenderer"
step "FreeRDP (contrib/freerdp)"
"${HERE}/freerdp/build.sh" "${FREERDP}" "${NDK}"
step "The desktop's picture through shared memory (contrib/fb)"
"${HERE}/fb/build.sh" "${NDK}"

echo
echo "All built. Now build the APK, for example: ./gradlew assembleRelease"
