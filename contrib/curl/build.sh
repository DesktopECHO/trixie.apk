#!/bin/sh
# Builds Trixie.apk's curl from source: a static program for Android 5.0
# (API 21) and newer, for armeabi-v7a and arm64-v8a, with HTTP/2 and HTTP/3
# (ngtcp2 on OpenSSL's QUIC interface),
# that trusts only the certificate list Trixie.apk ships and keeps current
# (files/etc/cacert.pem, Mozilla's list as curl.se publishes it), never
# Android's.
#
#   contrib/curl/build.sh NDK [WORK]
#
# NDK is an Android NDK, r28 or newer; WORK (default ./build-curl) holds the
# downloads and the builds. Every source (curl, OpenSSL, nghttp2, nghttp3,
# ngtcp2, the certificate list) is checked against the SHA-256 below,
# as its project publishes it. Puts the programs in app/src/main/assets/bin
# and the certificate list in app/src/main/assets/env/etc. Needs curl, make,
# perl and a C compiler for the build machine.

set -e

API=21

CURL_VERSION=8.23.0
CURL_SHA256=8dadd7d2536a314f982ad05a651b713f426bf7d02cc2c76cffb9796f2218e6c5
OPENSSL_VERSION=4.1.0
OPENSSL_SHA256=50c17baf54cb008f6ce42d50deb4b28050a1aad711636cabd4b241c7e90cc2fd
NGHTTP2_VERSION=1.71.0
NGHTTP2_SHA256=c0f55121d88650e4b9227aec28cebaf664d2417ca60fe70be0f8d38829f52116
NGHTTP3_VERSION=1.19.0
NGHTTP3_SHA256=228e17f5cc3d4de7bfced9912bd09de30e7f45741cc47503cf88d3fa9209e155
NGTCP2_VERSION=1.26.0
NGTCP2_SHA256=7804aa0fa1c39942ba322a90805824c37231f7675b08d0c3cc4332858a7b085e
# Mozilla's certificates, as curl.se publishes them on that date.
CACERT_DATE=2026-11-05
CACERT_SHA256=427c064216761a1e72a8b30f0d954d08cb6e4435a82091fb865afd20c8497285

# Where the app keeps the list: curl reads it there by default.
CA_BUNDLE=/data/data/com.desktopecho.trixie/files/etc/cacert.pem

NDK=$(cd "${1:?Android NDK}" && pwd)
WORK=$(mkdir -p "${2:-build-curl}" && cd "${2:-build-curl}" && pwd)
HERE=$(cd "$(dirname "$0")" && pwd)
ASSETS=$(cd "${HERE}/../../app/src/main/assets" && pwd)
TOOLCHAIN=$(ls -d "${NDK}"/toolchains/llvm/prebuilt/*/ | head -n 1)
JOBS=$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)

sha256() {
	if command -v sha256sum >/dev/null 2>&1; then
		sha256sum "$1" | cut -d' ' -f1
	else
		shasum -a 256 "$1" | cut -d' ' -f1
	fi
}

# get URL SHA256 FILE: downloads URL to WORK/FILE once, and checks it.
get() {
	if [ ! -f "${WORK}/$3" ]; then
		curl -fsSL -o "${WORK}/$3.part" "$1"
		mv "${WORK}/$3.part" "${WORK}/$3"
	fi
	if [ "$(sha256 "${WORK}/$3")" != "$2" ]; then
		echo "$3 does not match its SHA-256" >&2
		exit 1
	fi
}

get "https://curl.se/download/curl-${CURL_VERSION}.tar.xz" "${CURL_SHA256}" \
	"curl-${CURL_VERSION}.tar.xz"
get "https://github.com/openssl/openssl/releases/download/openssl-${OPENSSL_VERSION}/openssl-${OPENSSL_VERSION}.tar.gz" \
	"${OPENSSL_SHA256}" "openssl-${OPENSSL_VERSION}.tar.gz"
get "https://github.com/nghttp2/nghttp2/releases/download/v${NGHTTP2_VERSION}/nghttp2-${NGHTTP2_VERSION}.tar.xz" \
	"${NGHTTP2_SHA256}" "nghttp2-${NGHTTP2_VERSION}.tar.xz"
get "https://github.com/ngtcp2/nghttp3/releases/download/v${NGHTTP3_VERSION}/nghttp3-${NGHTTP3_VERSION}.tar.xz" \
	"${NGHTTP3_SHA256}" "nghttp3-${NGHTTP3_VERSION}.tar.xz"
get "https://github.com/ngtcp2/ngtcp2/releases/download/v${NGTCP2_VERSION}/ngtcp2-${NGTCP2_VERSION}.tar.xz" \
	"${NGTCP2_SHA256}" "ngtcp2-${NGTCP2_VERSION}.tar.xz"
get "https://curl.se/ca/cacert-${CACERT_DATE}.pem" "${CACERT_SHA256}" \
	"cacert-${CACERT_DATE}.pem"

# Trixie.apk's names for the ABIs (assets/bin/<name>), OpenSSL's targets and
# the compilers' triples.
for abi in arm64 arm; do
	case "${abi}" in
	arm64) bin=arm_64 ossl=android-arm64 host=aarch64-linux-android clang=aarch64-linux-android ;;
	arm) bin=arm ossl=android-arm host=arm-linux-androideabi clang=armv7a-linux-androideabi ;;
	esac
	echo "== ${abi}"
	out="${WORK}/${abi}"
	prefix="${out}/prefix"
	rm -rf "${out}"
	mkdir -p "${prefix}"
	for tarball in "openssl-${OPENSSL_VERSION}.tar.gz" "nghttp2-${NGHTTP2_VERSION}.tar.xz" \
		"nghttp3-${NGHTTP3_VERSION}.tar.xz" "ngtcp2-${NGTCP2_VERSION}.tar.xz" \
		"curl-${CURL_VERSION}.tar.xz"; do
		tar -xf "${WORK}/${tarball}" -C "${out}"
	done

	export PATH="${TOOLCHAIN}bin:${PATH}"
	export ANDROID_NDK_ROOT="${NDK}" ANDROID_NDK_HOME="${NDK}"
	export CC="${clang}${API}-clang" AR=llvm-ar RANLIB=llvm-ranlib STRIP=llvm-strip
	export CFLAGS="-O2 -fPIC" LDFLAGS=""
	export PKG_CONFIG_LIBDIR="${prefix}/lib/pkgconfig" PKG_CONFIG_PATH=

	# OpenSSL: libraries only, without loadable modules, which a static
	# program cannot load.
	# clang sets __ANDROID_API__ itself: without -U, every file warns that it is
	# set again.
	(cd "${out}/openssl-${OPENSSL_VERSION}" &&
		./Configure "${ossl}" -U__ANDROID_API__ -D__ANDROID_API__=${API} no-shared no-module no-tests \
			no-docs no-apps --prefix="${prefix}" --libdir=lib &&
		make -j"${JOBS}" build_libs >/dev/null &&
		make install_dev >/dev/null)

	for lib in nghttp2 nghttp3; do
		version=$(eval echo "\${$(echo ${lib} | tr a-z A-Z)_VERSION}")
		(cd "${out}/${lib}-${version}" &&
			./configure --host="${host}" --prefix="${prefix}" --enable-lib-only \
				--disable-shared --enable-static >/dev/null &&
			make -j"${JOBS}" >/dev/null && make install >/dev/null)
	done

	# ngtcp2, with its crypto part on OpenSSL's own QUIC interface.
	(cd "${out}/ngtcp2-${NGTCP2_VERSION}" &&
		./configure --host="${host}" --prefix="${prefix}" --enable-lib-only \
			--disable-shared --enable-static --with-openssl \
			--without-gnutls --without-boringssl --without-wolfssl \
			--without-picotls >/dev/null &&
		make -j"${JOBS}" >/dev/null && make install >/dev/null)

	# curl: one static program. It trusts only CA_BUNDLE: no certificate
	# folder and no other default.
	(cd "${out}/curl-${CURL_VERSION}" &&
		./configure --host="${host}" --prefix="${prefix}" \
			--disable-shared --enable-static \
			--with-openssl="${prefix}" --with-ngtcp2="${prefix}" \
			--with-nghttp2="${prefix}" --with-nghttp3="${prefix}" \
			--with-ca-bundle="${CA_BUNDLE}" --without-ca-path --without-ca-fallback \
			--without-libpsl --without-libidn2 --without-brotli --without-zstd \
			--without-zlib --without-libssh2 --disable-ldap --disable-docs \
			--disable-manual --enable-threaded-resolver >/dev/null &&
		make -j"${JOBS}" curl_LDFLAGS=-all-static \
			LDFLAGS="-L${prefix}/lib -static" \
			LIBS="$(sed -n 's/^LIBS = //p' src/Makefile) -ldl" >/dev/null)

	mkdir -p "${ASSETS}/bin/${bin}"
	cp "${out}/curl-${CURL_VERSION}/src/curl" "${ASSETS}/bin/${bin}/curl"
	llvm-strip "${ASSETS}/bin/${bin}/curl"
done

mkdir -p "${ASSETS}/env/etc"
cp "${WORK}/cacert-${CACERT_DATE}.pem" "${ASSETS}/env/etc/cacert.pem"
ls -l "${ASSETS}"/bin/*/curl "${ASSETS}/env/etc/cacert.pem"
