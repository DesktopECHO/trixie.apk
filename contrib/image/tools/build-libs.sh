#!/bin/sh
# build-libs.sh: builds Trixie's small libraries (libtrixie-*.so, the
# sources in app/src/main/assets/env/include/init/files/common/usr/local/src/trixie)
# for both of the app's architectures, in Debian trixie containers, and puts
# them in the app, where its init component copies them into a container:
#
#   app/src/main/assets/env/include/init/files/arm64/usr/local/lib/
#   app/src/main/assets/env/include/init/files/armv7/usr/local/lib/
#
# Each library comes with LIB.source, the SHA-256 of the three files it is
# built from (trixie-NAME.c, .needs and .gives, in that order). The app
# copies a library into a container only when it was built from the sources
# the app brings now, and the container's copy was not; trixie-lib-build
# writes the same stamp, so a library built in the container from those
# sources is left as it is.
#
# Run it from the source's top folder on a Linux computer with podman (or
# docker, with ENGINE=docker) and qemu-user's binfmt handlers for arm and
# aarch64; it needs the network for the containers' gcc. It builds with
# trixie-lib-build itself, so a library here is the one a container would
# build, checked against its lists the same way.
#
#   contrib/image/tools/build-libs.sh [NAME...]
#
# NAME is a library as trixie-lib-build names it (pidfd, lock); with one or
# more only those are built, and the others stay as they are. One that only
# armhf takes (uname, time64) cannot be named.

set -e
ENGINE=${ENGINE:-podman}
TOP=$(pwd)
INIT=app/src/main/assets/env/include/init/files
[ -f "${INIT}/common/usr/local/bin/trixie-lib-build" ] ||
    { echo "Run this from the top folder of Trixie.apk's source." >&2; exit 1; }

# PLATFORM DIR [NAME...]: one container of the platform, trixie-lib-build in it, and
# what it built into INIT/DIR/usr/local/lib.
build() {
    out="${TOP}/${INIT}/$2/usr/local/lib"
    mkdir -p "${out}"
    platform="$1"
    shift 2
    [ $# -gt 0 ] || rm -f "${out}"/libtrixie-*.so "${out}"/libtrixie-*.so.source
    "${ENGINE}" run --rm --platform "${platform}" \
        -v "${TOP}/${INIT}/common/usr/local:/mnt/local:ro" \
        -v "${out}:/mnt/out" \
        docker.io/library/debian:trixie sh -ec '
            mkdir -p /usr/local/src /usr/local/bin
            cp -r /mnt/local/src/trixie /usr/local/src/trixie
            cp /mnt/local/bin/trixie-lib-build /usr/local/bin/
            sh /usr/local/bin/trixie-lib-build --keep "$@"
            for lib in /usr/local/lib/libtrixie-*.so; do
                cp "${lib}" "${lib}.source" /mnt/out/
            done' sh "$@"
    ls -l "${out}"
}

build linux/arm64 arm64 "$@"
build linux/arm/v7 armv7 "$@"
