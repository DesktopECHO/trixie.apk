#!/bin/sh
# Builds Trixie's small libraries for the container's programs
# (libtrixie-*.so; the README of each, in contrib/, says what it does) for
# arm64 and armhf, with Debian's cross compilers.
#
#   contrib/libs/build.sh
#
# Puts them where the app's build takes them from, its init component's
# files for the container: arm64/usr/local/lib and armv7/usr/local/lib.
# Each comes with LIB.source, the SHA-256 of what it was built from
# (trixie-NAME.c, .needs and .gives, in that order): the app copies a library
# into a container only when it was built from the sources the app brings.
#
# The libraries are for Debian's programs, not Android's, so this takes
# Debian 13's gcc-aarch64-linux-gnu and gcc-arm-linux-gnueabihf, not the NDK.
# Elsewhere, in a container, from the source's top folder:
#
#   podman run --rm -v "$PWD:/src" -w /src docker.io/library/debian:trixie sh -c \
#       'apt-get update && apt-get install -y --no-install-recommends \
#        gcc-aarch64-linux-gnu gcc-arm-linux-gnueabihf && contrib/libs/build.sh'
#
# The sources are in the app too, in
# app/src/main/assets/env/include/init/files/common/usr/local/src/trixie, and
# trixie-lib-build beside them compiles and checks them, here and in a
# container alike.

set -e

FILES=$(cd "$(dirname "$0")/../../app/src/main/assets/env/include/init/files" && pwd)

for target in arm64:arm64 armhf:armv7; do
	out="${FILES}/${target#*:}/usr/local/lib"
	mkdir -p "${out}"
	rm -f "${out}"/libtrixie-*.so "${out}"/libtrixie-*.so.source
	sh "${FILES}/common/usr/local/bin/trixie-lib-build" --arch "${target%:*}" --to "${out}"
done
