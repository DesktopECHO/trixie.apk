#!/bin/sh
# Builds the virgl renderer Trixie.apk runs on the Android side, which draws
# with the phone's GPU what Mesa's virpipe driver in the container sends it:
# virglrenderer and libepoxy, for Android 5.0 (API 21) and newer, for
# armeabi-v7a and arm64-v8a.
#
#   contrib/virglrenderer/build.sh NDK [WORK]
#
# NDK is an Android NDK, r28 or newer; WORK (default ./build-virglrenderer)
# holds the downloads and the builds. The sources are checked against the
# commit ID and the SHA-256 sum below. Puts virgl_test_server_android,
# virgl_render_server_android (Venus, the Vulkan side), libvirglrenderer.so
# and libepoxy.so in app/src/main/assets/bin, and the licences in
# app/src/main/assets/env/licenses/virglrenderer.
# Needs curl, git, meson, ninja, pkg-config and Python 3; Python's yaml module is
# installed into WORK when Python lacks it.

set -e

API=21
VIRGL_VERSION=1.3.0
VIRGL_COMMIT=ca50e008863837e094747a69974dde3ae148aeaa # the tag virglrenderer-1.3.0
EPOXY_VERSION=1.5.10
EPOXY_SHA256=a7ced37f4102b745ac86d6a70a9da399cc139ff168ba6b8002b4d8d43c900c15

NDK=$(cd "${1:?Android NDK}" && pwd)
WORK=$(mkdir -p "${2:-build-virglrenderer}" && cd "${2:-build-virglrenderer}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
ASSETS=$(cd "${HERE}/../../app/src/main/assets" && pwd)
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)bin

sha256() {
	if command -v sha256sum >/dev/null 2>&1; then
		sha256sum "$1" | cut -d' ' -f1
	else
		shasum -a 256 "$1" | cut -d' ' -f1
	fi
}

download() { # file, address, SHA-256
	if [ ! -f "${WORK}/$1" ]; then
		curl -fsSL -o "${WORK}/$1.part" "$2"
		mv "${WORK}/$1.part" "${WORK}/$1"
	fi
	if [ "$(sha256 "${WORK}/$1")" != "$3" ]; then
		echo "$1 does not match its SHA-256" >&2
		exit 1
	fi
}

# virglrenderer comes from its Git repository, whose commit ID says what is in
# it: its server packs the archives it offers anew at times, and their SHA-256
# changes.
virgl="${WORK}/virglrenderer-${VIRGL_COMMIT}.git"
if ! git -C "${virgl}" cat-file -e "${VIRGL_COMMIT}^{tree}" 2>/dev/null; then
	rm -rf "${virgl}"
	git init -q --bare "${virgl}"
	git -C "${virgl}" fetch -q --depth 1 \
		https://gitlab.freedesktop.org/virgl/virglrenderer.git "${VIRGL_COMMIT}"
fi
download "libepoxy-${EPOXY_VERSION}.tar.gz" \
	"https://github.com/anholt/libepoxy/archive/refs/tags/${EPOXY_VERSION}.tar.gz" \
	"${EPOXY_SHA256}"

# virglrenderer makes some of its code with a Python program that needs yaml.
PYTHON=python3
if ! python3 -c 'import yaml' 2>/dev/null; then
	[ -x "${WORK}/python/bin/python3" ] || {
		python3 -m venv "${WORK}/python"
		"${WORK}/python/bin/pip" install -q pyyaml
	}
	PYTHON="${WORK}/python/bin/python3"
fi
PATH="$(dirname "${PYTHON}"):${PATH}"

# Trixie.apk's names for the ABIs (assets/bin/<name>), the compilers' and
# Meson's.
for abi in arm64 arm; do
	case "${abi}" in
	arm64) bin=arm_64 clang=aarch64-linux-android family=aarch64 cpu=armv8 ;;
	arm) bin=arm clang=armv7a-linux-androideabi family=arm cpu=armv7 ;;
	esac
	echo "== ${abi}"
	dir="${WORK}/${abi}"
	src="${dir}/virglrenderer-virglrenderer-${VIRGL_VERSION}"
	prefix="${dir}/prefix"
	rm -rf "${dir}"
	mkdir -p "${src}"
	git -C "${virgl}" archive -o "${dir}/virglrenderer.tar" "${VIRGL_COMMIT}"
	tar -xf "${dir}/virglrenderer.tar" -C "${src}"
	tar -xzf "${WORK}/libepoxy-${EPOXY_VERSION}.tar.gz" -C "${dir}"
	mv "${dir}/libepoxy-${EPOXY_VERSION}" "${src}/libepoxy"
	# Termux's patches name its prefix as @TERMUX_PREFIX@; here it is the
	# app's files folder.
	for patch in "${HERE}"/patches/*.patch; do
		sed 's|@TERMUX_PREFIX@|/data/data/com.desktopecho.trixie/files|g' "${patch}" |
			(cd "${src}" && patch -p1 -s)
	done

	cat > "${dir}/cross.ini" <<-EOF
	[binaries]
	c = '${TOOLCHAIN}/${clang}${API}-clang'
	cpp = '${TOOLCHAIN}/${clang}${API}-clang++'
	ar = '${TOOLCHAIN}/llvm-ar'
	strip = '${TOOLCHAIN}/llvm-strip'
	pkg-config = '$(command -v pkg-config)'
	python = '${PYTHON}'

	[properties]
	pkg_config_libdir = '${prefix}/lib/pkgconfig'

	[host_machine]
	system = 'android'
	cpu_family = '${family}'
	cpu = '${cpu}'
	endian = 'little'
	EOF

	PKG_CONFIG_LIBDIR="${prefix}/lib/pkgconfig" meson setup \
		"${dir}/epoxy-build" "${src}/libepoxy" \
		--cross-file "${dir}/cross.ini" --prefix "${prefix}" --libdir lib \
		--buildtype release -Degl=yes -Dglx=no -Dx11=false \
		-Dtests=false -Ddocs=false >/dev/null
	ninja -C "${dir}/epoxy-build" install >/dev/null

	# Venus, virglrenderer's Vulkan, runs in its own program, the render
	# server, which loads the phone's Vulkan when a client asks for it (none
	# below Android 7, and the rest still works there); its contexts are
	# threads of it (render-server-worker=thread).
	PKG_CONFIG_LIBDIR="${prefix}/lib/pkgconfig" meson setup \
		"${dir}/virgl-build" "${src}" \
		--cross-file "${dir}/cross.ini" --prefix "${prefix}" --libdir lib \
		--buildtype release -Dplatforms=egl -Dvenus=true \
		-Drender-server-worker=thread -Dtests=false >/dev/null
	ninja -C "${dir}/virgl-build" install >/dev/null

	mkdir -p "${ASSETS}/bin/${bin}"
	"${TOOLCHAIN}/llvm-strip" -o "${ASSETS}/bin/${bin}/virgl_test_server_android" \
		"${prefix}/bin/virgl_test_server"
	"${TOOLCHAIN}/llvm-strip" -o "${ASSETS}/bin/${bin}/virgl_render_server_android" \
		"${prefix}/libexec/virgl_render_server"
	"${TOOLCHAIN}/llvm-strip" -o "${ASSETS}/bin/${bin}/libvirglrenderer.so" \
		"${prefix}/lib/libvirglrenderer.so"
	"${TOOLCHAIN}/llvm-strip" -o "${ASSETS}/bin/${bin}/libepoxy.so" \
		"${prefix}/lib/libepoxy.so"
done

licenses="${ASSETS}/env/licenses/virglrenderer"
mkdir -p "${licenses}"
cp "${src}/COPYING" "${licenses}/COPYING-virglrenderer"
cp "${src}/libepoxy/COPYING" "${licenses}/COPYING-libepoxy"
cp "${HERE}/COPYING-gl4es" "${licenses}/COPYING-gl4es"
printf 'virglrenderer %s and libepoxy %s, built by contrib/virglrenderer/build.sh\n' \
	"${VIRGL_VERSION}" "${EPOXY_VERSION}" > "${licenses}/VERSION"
ls -l "${ASSETS}"/bin/*/virgl_*_server_android "${ASSETS}"/bin/*/lib*.so
