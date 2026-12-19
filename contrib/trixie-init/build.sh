#!/bin/sh
# Builds trixie-init, the Debian package of the container's init system, for
# arm64 and armhf, where the app's build takes it from:
#
#     contrib/trixie-init/build.sh
#
#     app/src/main/assets/env/include/init/files/ARCH/trixie-init.deb
#     app/src/main/assets/env/include/init/files/ARCH/trixie-init.build
#
# (ARCH is the app's name for it, arm64 or armv7.) The second holds the
# package's version and a sum of what is in it, as the package itself does in
# /usr/share/trixie-init/build: by these the app sees at a start whether the
# container has the package it brings.
#
# The package is made by make-deb.py, with no Debian tools, as this is part
# of the app's build (contrib/build-all.sh): F-Droid's has none, and has to
# make the very same APK. Needs Python 3, and git and Go for initd and its
# systemctl (tools/initd/build.sh).
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "${HERE}/../.." && pwd)
DEST="${ROOT}/app/src/main/assets/env/include/init/files"
# Raise it for a release that changes the package. The app does not replace
# a package of a higher version.
VERSION=2.0.2

WORK=$(mktemp -d "${TMPDIR:-/tmp}/trixie-init.XXXXXX")
trap 'rm -rf "${WORK:?}"' EXIT

"${ROOT}/tools/initd/build.sh" "${WORK}"
for pair in arm64:arm64 armhf:armv7; do
	arch="${pair%:*}"
	dir="${DEST}/${pair#*:}"
	mkdir -p "${dir}"
	python3 "${HERE}/make-deb.py" "${VERSION}" "${arch}" \
		"${WORK}/${pair#*:}" "${dir}/trixie-init.deb" "${dir}/trixie-init.build"
	echo "trixie-init $(cat "${dir}/trixie-init.build") for ${arch}"
done
