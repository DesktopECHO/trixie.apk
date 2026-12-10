#!/bin/sh
# Builds trixie-scrcpy, the Debian package of Ika's scrcpy for the container,
# for each ARCH (arm64 and armhf without any), into contrib/scrcpy/out:
#
#     contrib/scrcpy/build.sh [ARCH...]
#
# Each package is also put where the image takes it from,
# contrib/image/ARCH/usr/local/share/trixie/trixie-scrcpy.deb
# (contrib/image/tools/to-initd.sh installs it in the image).
#
# The server, a jar that runs on Android, is built here with the Android SDK
# (ANDROID_HOME, or ~/Library/Android/sdk or ~/Android/Sdk), with
# scrcpy/server/build_without_gradle.sh, and so is trixie-applist.jar
# (applist/), which lists Android's apps for the desktop's Android menu. The client is cross-built in a
# debian:trixie container with Debian's packaging (debian/), against
# Debian's FFmpeg and libusb for ARCH and the SDL3 contrib/sdl3/build.sh made
# (contrib/sdl3/out, which that script fills first). The container is run by
# CONTAINER, "podman" or "docker" by default, as found; the sources go in and
# the packages come out through its standard input and output, so a
# container on another machine does as well, for example on a Mac:
#
#     CONTAINER="limactl shell ika-f44 podman" contrib/scrcpy/build.sh
#
# The first build for an ARCH makes its build container, which takes a few
# minutes and Debian's archive; it is kept as the image
# localhost/trixie-scrcpy-build:ARCH-..., and later builds take under a minute.
#
# Needs a JDK (javac), and on the machine of the container, network access to
# Debian's archive for the first build.
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
SRC="${HERE}/scrcpy"
OUT="${HERE}/out"
# the SDL3 the client is built against and the image has (contrib/sdl3/build.sh)
SDL=${SDL:-${HERE}/../sdl3/out}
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

if [ -z "${ANDROID_HOME}" ]; then
	for sdk in "${HOME}/Library/Android/sdk" "${HOME}/Android/Sdk"; do
		[ -d "${sdk}/platforms" ] && ANDROID_HOME=${sdk} && break
	done
fi
[ -n "${ANDROID_HOME}" ] || { echo "build.sh: no Android SDK: set ANDROID_HOME" >&2; exit 1; }
export ANDROID_HOME

# the server: the newest platform and build tools the SDK has, from 36
newest() {
	ls "$1" 2>/dev/null | sed -n "$2" | sort -V | tail -n 1
}
export ANDROID_PLATFORM=${ANDROID_PLATFORM:-$(newest "${ANDROID_HOME}/platforms" 's/^android-\(3[6-9]\)$/\1/p')}
# (one with d8: an SDK can hold a folder of older tools under a newer name)
if [ -z "${ANDROID_BUILD_TOOLS}" ]; then
	for tools in $(ls "${ANDROID_HOME}/build-tools" 2>/dev/null | sed -n '/^3[6-9]\./p' | sort -rV); do
		[ -x "${ANDROID_HOME}/build-tools/${tools}/d8" ] && ANDROID_BUILD_TOOLS=${tools} && break
	done
fi
export ANDROID_BUILD_TOOLS
[ -n "${ANDROID_PLATFORM}" ] && [ -n "${ANDROID_BUILD_TOOLS}" ] ||
	{ echo "build.sh: the SDK needs platform 36 and build tools 36 or newer" >&2; exit 1; }

WORK=$(mktemp -d "${TMPDIR:-/tmp}/trixie-scrcpy.XXXXXX")
trap 'rm -rf "${WORK}"' EXIT
mkdir -p "${WORK}/server"
BUILD_DIR="${WORK}/server" bash "${SRC}/server/build_without_gradle.sh" >"${WORK}/server.log" 2>&1 ||
	{ cat "${WORK}/server.log" >&2; exit 1; }

# trixie-applist.jar: AppList, compiled against the platform's android.jar
# and dexed as the server is
mkdir -p "${WORK}/applist/classes"
javac -encoding UTF-8 --release 11 -nowarn \
	-cp "${ANDROID_HOME}/platforms/android-${ANDROID_PLATFORM}/android.jar" \
	-d "${WORK}/applist/classes" \
	"${HERE}/applist/com/desktopecho/trixie/apps/AppList.java"
(cd "${WORK}/applist/classes" &&
	"${ANDROID_HOME}/build-tools/${ANDROID_BUILD_TOOLS}/d8" --release --min-api 21 \
		--output "${WORK}/applist" com/desktopecho/trixie/apps/*.class)
(cd "${WORK}/applist" && rm -f trixie-applist.jar && zip -q trixie-applist.jar classes.dex)

# the source package: scrcpy, debian/ and the jars, and a changelog whose
# version is scrcpy's with +trixie1
version=$(sed -n "s/^ *version: *'\([^']*\)'.*/\1/p" "${SRC}/meson.build" | head -n 1)
[ -n "${version}" ] || { echo "build.sh: no version in meson.build" >&2; exit 1; }
mkdir -p "${WORK}/src"
(cd "${SRC}" && tar -cf - --exclude=./release --exclude=./doc --exclude=./assets .) |
	(cd "${WORK}/src" && tar -xf -)
cp -R "${HERE}/debian" "${WORK}/src/debian"
cp "${WORK}/server/scrcpy-server" "${WORK}/src/debian/scrcpy-server"
cp "${WORK}/applist/trixie-applist.jar" "${WORK}/src/debian/trixie-applist.jar"
{
	echo "trixie-scrcpy (${version}+trixie1) trixie; urgency=medium"
	echo
	echo "  * Ika's scrcpy ${version}, for Trixie.apk's container."
	echo
	echo " -- Trixie.apk <root@localhost>  $(date -R)"
} >"${WORK}/src/debian/changelog"

# The container the client is built in: debian:trixie with the cross compiler
# for ARCH and the packages debian/control asks for. It is made once per
# ARCH and kept as an image named after what it holds, so that a later build
# starts at once; a change to debian/control makes another.
builder() {
	arch=$1
	sdl0=$(ls "${SDL}"/libsdl3-0_*_"${arch}".deb 2>/dev/null | head -n 1)
	sdldev=$(ls "${SDL}"/libsdl3-dev_*_"${arch}".deb 2>/dev/null | head -n 1)
	[ -s "${sdl0}" ] && [ -s "${sdldev}" ] ||
		{ echo "build.sh: ${SDL} lacks libsdl3-0 and libsdl3-dev for ${arch}: run contrib/sdl3/build.sh ${arch}" >&2; exit 1; }
	id=$( (echo "${IMAGE} ${arch}"; cat "${HERE}/debian/control"; cksum <"${sdl0}"; cksum <"${sdldev}") | cksum | cut -d' ' -f1)
	tag="localhost/trixie-scrcpy-build:${arch}-${id}"
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	if ! ${CONTAINER} image inspect "${tag}" >/dev/null 2>&1; then
		echo "build.sh: making the build container ${tag}" >&2
		rm -rf "${WORK}/builder"
		mkdir -p "${WORK}/builder/debian" "${WORK}/builder/sdl3"
		cp "${HERE}/debian/control" "${WORK}/builder/debian/control"
		cp "${sdl0}" "${sdldev}" "${WORK}/builder/sdl3/"
		cat >"${WORK}/builder/Containerfile" <<-EOF
			FROM ${IMAGE}
			COPY debian/control /deps/debian/control
			COPY sdl3 /deps/sdl3
			RUN export DEBIAN_FRONTEND=noninteractive && \\
			    dpkg --add-architecture ${arch} && \\
			    apt-get update -q && \\
			    apt-get install -y -q --no-install-recommends \\
			        build-essential crossbuild-essential-${arch} dpkg-dev debhelper && \\
			    apt-get install -y -q --no-install-recommends /deps/sdl3/*.deb && \\
			    cd /deps && apt-get build-dep -y -q -a ${arch} . && \\
			    apt-get clean && rm -rf /var/lib/apt/lists/*
		EOF
		# shellcheck disable=SC2086
		(cd "${WORK}/builder" && tar -cf - Containerfile debian sdl3) |
			${CONTAINER} build -q -t "${tag}" -f Containerfile - >&2
	fi
	echo "${tag}"
}

mkdir -p "${OUT}"
for arch in "$@"; do
	echo "trixie-scrcpy ${version}+trixie1 for ${arch}"
	image=$(builder "${arch}")
	# shellcheck disable=SC2086 # CONTAINER is a command with its arguments
	(cd "${WORK}/src" && tar -cf - .) |
		${CONTAINER} run -i --rm --network=none "${image}" sh -c '
			set -e
			exec 3>&1 1>&2
			arch=$1
			mkdir -p /build/src && cd /build/src && tar -xf -
			dpkg-buildpackage -a "${arch}" -us -uc -b
			cd /build && tar -cf - ./*.deb >&3
		' sh "${arch}" | (cd "${OUT}" && tar -xf -)
	deb="${OUT}/trixie-scrcpy_${version}+trixie1_${arch}.deb"
	[ -s "${deb}" ] || { echo "build.sh: ${deb} was not built" >&2; exit 1; }
	mkdir -p "${HERE}/../image/${arch}/usr/local/share/trixie"
	cp "${deb}" "${HERE}/../image/${arch}/usr/local/share/trixie/trixie-scrcpy.deb"
done
ls -l "${OUT}"
