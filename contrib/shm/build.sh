#!/bin/sh
# Builds libtrixie-shm.so, the System V shared memory that every program in
# the container preloads (see trixie-shm.c and contrib/image/README.md,
# "Shared memory"), for the architecture of the system it runs on.
#
#   contrib/shm/build.sh
#
# Run it in a Debian 13 arm64 system and in an armhf one, with gcc and
# libc6-dev installed, as the library uses the container's C library. It puts
# the library where the image tool takes it from:
# contrib/image/arm64/usr/local/lib or contrib/image/armhf/usr/local/lib.

set -e

HERE=$(cd "$(dirname "$0")" && pwd)
ARCH=$(dpkg --print-architecture)
case "${ARCH}" in
arm64 | armhf) ;;
*) echo "The image is arm64 or armhf, and this system is ${ARCH}" >&2; exit 1 ;;
esac
OUT="${HERE}/../image/${ARCH}/usr/local/lib"

mkdir -p "${OUT}"
gcc -O2 -fPIC -shared -Wall -o "${OUT}/libtrixie-shm.so" "${HERE}/trixie-shm.c"
echo "Built ${OUT}/libtrixie-shm.so"
