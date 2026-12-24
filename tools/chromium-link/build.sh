#!/bin/sh
# Builds trixie-chromium-link (main.go says what it does), which Trixie.apk
# puts in a 32-bit container, from the source here.
#
#   tools/chromium-link/build.sh
#
# Needs Go 1.24 or newer; cross-compiles on any host. The program is static,
# so it runs in any container whatever its C library.
# Go leaves the git commit out of it (-buildvcs=false), so the same source
# gives the same program whichever commit it is built from, and an image
# keeps the one the next release's app brings.
set -eu

cd "$(dirname "$0")"
dest="../../app/src/main/assets/env/include/init/files/armv7/usr/local/bin"
mkdir -p "${dest}"
CGO_ENABLED=0 GOOS=linux GOARCH=arm GOARM=7 \
    go build -trimpath -buildvcs=false -ldflags "-s -w" -o "${dest}/trixie-chromium-link" .
echo "Built trixie-chromium-link for armv7 in ${dest}"
