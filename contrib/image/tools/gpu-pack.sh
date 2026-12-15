#!/bin/sh
# gpu-pack.sh OUT
#
# Run in a container, as root, after trixie-turnip-build and
# trixie-hybris-build have built their drivers there. Packs what each one
# installed into OUT/turnip.tar.gz and OUT/hybris.tar.gz, with
# OUT/turnip.sha256 and OUT/hybris.sha256, the SHA-256 of the build script
# that made it. OUT is then contrib/image/arm64/usr/local/share/trixie/gpu or
# contrib/image/armhf/usr/local/share/trixie/gpu, by the container's
# architecture, and to-initd.sh unpacks them into every image of it.
#
# Neither build holds anything of the device it ran on (see the scripts'
# own notes), so one container of each architecture makes the prebuilt
# drivers for every device.

set -e
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
umask 022
OUT="${1:?Usage: gpu-pack.sh OUT}"
mkdir -p "${OUT}"
case "$(dpkg --print-architecture)" in
arm64) triplet=aarch64-linux-gnu ;;
armhf) triplet=arm-linux-gnueabihf ;;
*) echo "Not an arm64 or armhf container." >&2; exit 1 ;;
esac

# pack NAME STAMP PATH...: the archive holds PATH... (relative to /), and
# STAMP, the build script's own note of what it built, must be among them.
pack() {
    name=$1 stamp=$2
    shift 2
    [ -f "/${stamp}" ] || { echo "${name}: /${stamp} is missing: run trixie-${name}-build first" >&2; exit 1; }
    for p in "$@"; do
        [ -e "/${p}" ] || { echo "${name}: /${p} is missing" >&2; exit 1; }
    done
    tar -czf "${OUT}/${name}.tar.gz.new" --owner=0 --group=0 -C / "$@"
    mv -f "${OUT}/${name}.tar.gz.new" "${OUT}/${name}.tar.gz"
    sha256sum "/usr/local/bin/trixie-${name}-build" | cut -d' ' -f1 > "${OUT}/${name}.sha256"
    echo "${OUT}/${name}.tar.gz: $(head -1 "/${stamp}")"
}

lib="usr/local/lib/${triplet}"
# shellcheck disable=SC2046 # the two ICD files, one name each
pack turnip "${lib}/trixie-turnip-build" \
    "${lib}/libvulkan_freedreno.so" "${lib}/libvulkan_virtio.so" "${lib}/trixie-turnip-build" \
    $(cd / && ls usr/local/share/vulkan/icd.d/freedreno_icd.*.json usr/local/share/vulkan/icd.d/virtio_icd.*.json)
pack hybris usr/lib/hybris/trixie-hybris-build usr/lib/hybris
