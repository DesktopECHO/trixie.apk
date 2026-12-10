#!/bin/sh
# Builds Debian's newest release of SDL3 (3.4) for the container, whose own
# (trixie's 3.2.10)
# loses track of a maximized window under Xfce: an Android app's window
# (trixie-scrcpy) that opened maximized was then taken for a window that is
# not, and a drag of its top bar no longer took it off the top. For each ARCH
# (arm64 and armhf without any), into contrib/sdl3/out:
#
#     contrib/sdl3/build.sh [ARCH...]
#
# The library's package is also put where the image takes it from,
# contrib/image/ARCH/usr/local/share/trixie/sdl3/libsdl3-0_VERSION_ARCH.deb
# (contrib/image/tools/to-initd.sh installs it in the image and holds its
# version); the package of an older version there is removed.
#
# The source is Debian's libsdl3 of SUITE, "sid" by default ("experimental"
# has snapshots of the next release), built as it is with Debian's packaging, without
# its tests and documentation, as version VERSION+trixie1. It is cross-built
# in a debian:trixie container, against trixie's libraries, so the package
# installs on trixie. The container is run by CONTAINER, "podman" or
# "docker" by default, as found; the packages come out through its standard
# output, so a container on another machine does as well, for example on a
# Mac:
#
#     CONTAINER="limactl shell ika-f44 podman" contrib/sdl3/build.sh
#
# Needs, on the machine of the container, network access to Debian's archive.
# A build takes some minutes for each ARCH.
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
OUT="${HERE}/out"
IMAGE=${IMAGE:-docker.io/library/debian:trixie}
SUITE=${SUITE:-sid}
MIRROR=${MIRROR:-http://deb.debian.org/debian}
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

mkdir -p "${OUT}"
for arch in "$@"; do
	echo "libsdl3 of ${SUITE} for ${arch}"
	rm -f "${OUT}"/*_"${arch}".deb
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	${CONTAINER} run -i --rm "${IMAGE}" sh -c '
		set -e
		exec 3>&1 1>&2
		arch=$1 suite=$2 mirror=$3
		export DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8
		# the source of SUITE only: every library comes from trixie
		echo "deb-src ${mirror} ${suite} main" >/etc/apt/sources.list.d/sdl3-source.list
		# (and debhelper from trixie-backports, as new as the packaging asks)
		echo "deb ${mirror} trixie-backports main" >/etc/apt/sources.list.d/sdl3-backports.list
		dpkg --add-architecture "${arch}"
		apt-get update -q
		apt-get install -y -q --no-install-recommends \
			build-essential "crossbuild-essential-${arch}" dpkg-dev devscripts fakeroot
		apt-get install -y -q --no-install-recommends \
			debhelper/trixie-backports libdebhelper-perl/trixie-backports
		mkdir -p /build && cd /build
		apt-get source -q --only-source "libsdl3/${suite}"
		cd libsdl3-*/
		version=$(dpkg-parsechangelog -S Version)
		{
			echo "libsdl3 (${version}+trixie1) trixie; urgency=medium"
			echo
			echo "  * Debian ${suite}'"'"'s libsdl3 ${version}, built for trixie, for"
			echo "    Trixie.apk'"'"'s container."
			echo
			echo " -- Trixie.apk <root@localhost>  $(date -R)"
			echo
			cat debian/changelog
		} >debian/changelog.new
		mv debian/changelog.new debian/changelog
		export DEB_BUILD_OPTIONS="nocheck nodoc parallel=$(nproc)"
		export DEB_BUILD_PROFILES="cross nocheck nodoc"
		apt-get build-dep -y -q --no-install-recommends -a "${arch}" \
			-o APT::Build-Profiles="cross,nocheck,nodoc" .
		dpkg-buildpackage -a "${arch}" -us -uc -b -Pcross,nocheck,nodoc
		cd /build && tar -cf - ./*.deb >&3
	' sh "${arch}" "${SUITE}" "${MIRROR}" | (cd "${OUT}" && tar -xf -)
	deb=$(ls "${OUT}"/libsdl3-0_*_"${arch}".deb 2>/dev/null | head -n 1)
	[ -s "${deb}" ] || { echo "build.sh: libsdl3-0 for ${arch} was not built" >&2; exit 1; }
	dir="${HERE}/../image/${arch}/usr/local/share/trixie/sdl3"
	mkdir -p "${dir}"
	rm -f "${dir}"/libsdl3-0_*.deb
	cp "${deb}" "${dir}/"
done
ls -l "${OUT}"
