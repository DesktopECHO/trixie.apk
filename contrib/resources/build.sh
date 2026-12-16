#!/bin/sh
# Builds gnome-resources, the Debian package of GNOME's Resources (a system
# monitor) for the container, for each ARCH (arm64 and armhf without any),
# into contrib/resources/out:
#
#     contrib/resources/build.sh [ARCH...]
#
# Each package is also put where the image takes it from,
# contrib/image/ARCH/usr/local/share/trixie/gnome-resources.deb
# (contrib/image/tools/to-initd.sh installs it in the image).
#
# Debian has no package of Resources. The source is the project's release
# VERSION, checked against its SHA-256, with the patches in debian/patches:
# they let it run with trixie's libadwaita 1.7, on this desktop and on
# Android's kernels, and add Device Info, pinned devices and five-minute
# charts. It is cross-built in a debian:trixie container against trixie's
# libraries, with the Rust of RUST (trixie's is too old for it), which
# Debian's rustup downloads, and the crates Resources' Cargo.lock names. The
# container is run by CONTAINER, "podman" or "docker" by default, as found;
# the sources go in and the packages come out through its standard input and
# output, so a container on another machine does as well, for example on a
# Mac:
#
#     CONTAINER="limactl shell ika-f44 podman" contrib/resources/build.sh
#
# Needs curl, and on the machine of the container, network access to Debian's
# archive, static.rust-lang.org and crates.io, and 4 GB of disk.
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/out"
VERSION=51.0
SHA256=c67bf0c4f1d7c865ef4e3fa8997a228e160d8884e70aaf0856af19ac81d4090f
# the package's own number: raise it for a change to debian/
REVISION=7
RUST=1.93.0
IMAGE=${IMAGE:-docker.io/library/debian:trixie}
[ $# -gt 0 ] || set -- arm64 armhf

if [ -z "${CONTAINER}" ]; then
	if command -v podman >/dev/null 2>&1; then
		CONTAINER=podman
	elif command -v docker >/dev/null 2>&1; then
		CONTAINER=docker
	else
		echo "build.sh: no podman or docker: set CONTAINER" >&2
		exit 1
	fi
fi

WORK=$(mktemp -d "${TMPDIR:-/tmp}/trixie-resources.XXXXXX")
trap 'rm -rf "${WORK}"' EXIT
orig="gnome-resources_${VERSION}.orig.tar.gz"
curl -fsSL -o "${WORK}/${orig}" \
	"https://gitlab.gnome.org/GNOME/Incubator/resources/-/archive/${VERSION}/resources-${VERSION}.tar.gz"
sum=$( (sha256sum "${WORK}/${orig}" 2>/dev/null || shasum -a 256 "${WORK}/${orig}") | cut -d' ' -f1)
[ "${sum}" = "${SHA256}" ] ||
	{ echo "build.sh: the source's SHA-256 is ${sum}, not ${SHA256}" >&2; exit 1; }
cp -R "${HERE}/debian" "${WORK}/debian"
version="${VERSION}-${REVISION}+trixie1"
{
	echo "gnome-resources (${version}) trixie; urgency=medium"
	echo
	echo "  * Resources ${VERSION}, for Trixie.apk's container."
	echo
	echo " -- Trixie.apk <root@localhost>  $(date '+%a, %d %b %Y %H:%M:%S %z')"
} >"${WORK}/debian/changelog"

mkdir -p "${OUT}"
for arch in "$@"; do
	echo "gnome-resources ${version} for ${arch}"
	rm -f "${OUT}"/*_"${arch}".deb
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	(cd "${WORK}" && COPYFILE_DISABLE=1 tar -cf - "${orig}" debian) |
		${CONTAINER} run -i --rm "${IMAGE}" sh -c '
			set -e
			exec 3>&1 1>&2
			arch=$1 version=$2 rust=$3
			export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8
			mkdir -p /build && cd /build && tar --no-same-owner -xf -
			mkdir src && tar -xzf ./*.orig.tar.gz --strip-components=1 -C src
			mv debian src/
			case "${arch}" in
			armhf) target=armv7-unknown-linux-gnueabihf ;;
			arm64) target=aarch64-unknown-linux-gnu ;;
			*) echo "build.sh: no Rust target for ${arch}" >&2; exit 1 ;;
			esac
			dpkg --add-architecture "${arch}"
			apt-get update -q
			apt-get install -y -q --no-install-recommends \
				build-essential "crossbuild-essential-${arch}" dpkg-dev \
				debhelper ca-certificates rustup
			cd src
			apt-get build-dep -y -q --no-install-recommends -a "${arch}" .
			apt-get clean
			rustup toolchain install "${rust}" --profile minimal --target "${target}"
			rustup default "${rust}"
			REAL_CARGO=$(rustup which cargo)
			export REAL_CARGO
			PATH="${REAL_CARGO%/*}:${PATH}"
			dpkg-buildpackage -a "${arch}" -us -uc -b
			cd /build && tar -cf - ./*.deb >&3
		' sh "${arch}" "${version}" "${RUST}" | (cd "${OUT}" && tar -xf -)
	deb="${OUT}/gnome-resources_${version}_${arch}.deb"
	[ -s "${deb}" ] || { echo "build.sh: ${deb} was not built" >&2; exit 1; }
	mkdir -p "${HERE}/../image/${arch}/usr/local/share/trixie"
	cp "${deb}" "${HERE}/../image/${arch}/usr/local/share/trixie/gnome-resources.deb"
done
ls -l "${OUT}"
