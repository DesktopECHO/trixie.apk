#!/bin/sh
# Builds libgetentropy_shim.so, the getentropy() that every program in an
# armhf container preloads (see getentropy_shim.c), with Debian's cross
# compiler, and puts it where the image tool takes it from:
# contrib/image/armhf/usr/local/lib.
#
#   contrib/getentropy/build.sh
#
# The library is for Debian's programs, not Android's, so this takes
# Debian 13's gcc-arm-linux-gnueabihf, not the NDK. Elsewhere, in a
# container, from the source's top folder:
#
#   podman run --rm -v "$PWD:/src" -w /src docker.io/library/debian:trixie sh -c \
#       'apt-get update && apt-get install -y --no-install-recommends \
#        gcc-arm-linux-gnueabihf && contrib/getentropy/build.sh'

set -e

CROSS=arm-linux-gnueabihf-
HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/../image/armhf/usr/local/lib"
LIB=libgetentropy_shim.so

mkdir -p "${OUT}"
OUT=$(cd "${OUT}" && pwd)
"${CROSS}gcc" -marm -O2 -fPIC -shared -nostdlib -ffreestanding -fno-builtin \
	-fno-stack-protector -fvisibility=hidden -Wall -Wextra \
	-Wl,--hash-style=both -Wl,-z,noexecstack -Wl,-soname,"${LIB}" \
	-s -o "${OUT}/${LIB}.new" "${HERE}/getentropy_shim.c"

# It gives getentropy(), takes __errno_location() and links no library.
if [ "$("${CROSS}nm" -D "${OUT}/${LIB}.new" | awk '{ print $(NF - 1), $NF }' | sort | tr '\n' ' ')" != \
	"T getentropy U __errno_location " ] ||
	"${CROSS}readelf" -d "${OUT}/${LIB}.new" | grep -q NEEDED; then
	echo "${LIB} gives or takes more than it should; not installed" >&2
	"${CROSS}nm" -D "${OUT}/${LIB}.new" >&2
	rm -f "${OUT}/${LIB}.new"
	exit 1
fi
mv -f "${OUT}/${LIB}.new" "${OUT}/${LIB}"
echo "Built ${OUT}/${LIB}"
