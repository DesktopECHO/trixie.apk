#!/bin/sh
# Builds the initd and systemctl binaries of the container's init system, for
# arm64 and armv7, from EdwardLab/initd at a fixed commit with Trixie's patch
# (initd-trixie.patch) applied:
#
#   tools/initd/build.sh FOLDER
#
# They go in FOLDER/arm64 and FOLDER/armv7. contrib/trixie-init/build.sh runs
# this and makes the package they reach the container in.
#
# Needs git and Go 1.24.3 or newer; cross-compiles on any host. The binaries
# are static, so they run in any container whatever its C library.
set -eu

REPO="https://github.com/EdwardLab/initd"
COMMIT="a19238fd4399d5aee2a98c6080801547ce835d49"

here="$(cd "$(dirname "$0")" && pwd)"
mkdir -p "${1:?Usage: tools/initd/build.sh FOLDER}"
dest="$(cd "$1" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "${work}"' EXIT

git clone -q "${REPO}" "${work}/initd"
cd "${work}/initd"
git checkout -q "${COMMIT}"
git apply "${here}/initd-trixie.patch"

build() { # GOARCH GOARM directory
    mkdir -p "${dest}/$3"
    for cmd in initd systemctl; do
        CGO_ENABLED=0 GOOS=linux GOARCH="$1" GOARM="$2" \
            go build -trimpath -ldflags "-s -w" \
            -o "${dest}/$3/${cmd}" "./cmd/${cmd}"
    done
}
build arm64 "" arm64
build arm 7 armv7
echo "Built initd and systemctl for arm64 and armv7 in ${dest}"
