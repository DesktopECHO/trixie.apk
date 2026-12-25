#!/bin/sh
# Builds whiskermenu-pi, the Debian package of the menu's Pi-hole button,
# for each ARCH (arm64 and armhf without any), into contrib/phi/out:
#
#     contrib/phi/build.sh [ARCH...]
#
# It is cross-built in a debian:trixie container with Debian's packaging
# (debian/). The container is run by CONTAINER, "podman" or "docker" by
# default, as found; the sources go in and the packages come out through its
# standard input and output, so a container on another machine does as well,
# for example on a Mac:
#
#     CONTAINER="limactl shell ika-f44 podman" contrib/phi/build.sh
#
# The first build for an ARCH makes its build container, which takes a few
# minutes and Debian's archive; it is kept as the image
# localhost/trixie-phi-build:ARCH-..., and later builds take seconds.
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/out"
# the package's own number: raise it for a change to debian/
REVISION=1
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

WORK=$(mktemp -d "${TMPDIR:-/tmp}/trixie-phi.XXXXXX")
trap 'rm -rf "${WORK:?}"' EXIT
version=$(sed -n "s/^ *version: *'\([^']*\)'.*/\1/p" "${HERE}/meson.build" | head -n 1)
[ -n "${version}" ] || { echo "build.sh: no version in meson.build" >&2; exit 1; }
version="${version}+trixie${REVISION}"
mkdir -p "${WORK}/src" "${OUT}"
for part in LICENSE meson.build src icons debian; do
	cp -R "${HERE}/${part}" "${WORK}/src/${part}"
done
{
	echo "whiskermenu-pi (${version}) trixie; urgency=medium"
	echo
	echo "  * Phi, the Pi-hole indicator, in the Whisker menu."
	echo
	echo " -- Trixie.apk <root@localhost>  $(LC_ALL=C date '+%a, %d %b %Y %H:%M:%S %z')"
} >"${WORK}/src/debian/changelog"

# The build container for ARCH, named after what it holds: a change to
# debian/control makes another.
builder() {
	arch=$1
	id=$( (echo "${IMAGE} ${arch}"; cat "${HERE}/debian/control") | cksum | cut -d' ' -f1)
	tag="localhost/trixie-phi-build:${arch}-${id}"
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	if ! ${CONTAINER} image inspect "${tag}" >/dev/null 2>&1; then
		echo "build.sh: making the build container ${tag}" >&2
		mkdir -p "${WORK}/${arch}/debian"
		cp "${HERE}/debian/control" "${WORK}/${arch}/debian/control"
		cat >"${WORK}/${arch}/Containerfile" <<-EOF
			FROM ${IMAGE}
			COPY debian/control /deps/debian/control
			RUN export DEBIAN_FRONTEND=noninteractive && \\
			    dpkg --add-architecture ${arch} && \\
			    apt-get update -q && \\
			    apt-get install -y -q --no-install-recommends \\
			        build-essential crossbuild-essential-${arch} dpkg-dev debhelper && \\
			    cd /deps && apt-get build-dep -y -q --no-install-recommends -a ${arch} . && \\
			    apt-get clean
		EOF
		# shellcheck disable=SC2086
		(cd "${WORK}/${arch}" && tar -cf - Containerfile debian) |
			${CONTAINER} build -q -t "${tag}" -f Containerfile - >&2
	fi
	echo "${tag}"
}

for arch in "$@"; do
	echo "whiskermenu-pi ${version} for ${arch}"
	image=$(builder "${arch}")
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	(cd "${WORK}/src" && COPYFILE_DISABLE=1 tar --exclude .DS_Store -cf - .) |
		${CONTAINER} run -i --rm --network=none "${image}" sh -c '
			set -e
			exec 3>&1 1>&2
			mkdir -p /build/src && cd /build/src && tar --no-same-owner -xf -
			dpkg-buildpackage -a "$1" -us -uc -b
			cd /build && tar -cf - ./*.deb >&3
		' sh "${arch}" >"${WORK}/${arch}.tar"
	tar -xf "${WORK}/${arch}.tar" -C "${OUT}"
	[ -s "${OUT}/whiskermenu-pi_${version}_${arch}.deb" ] ||
		{ echo "build.sh: no package for ${arch}" >&2; exit 1; }
done
ls -l "${OUT}"
