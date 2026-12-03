curl in Trixie.apk
==================

Trixie.apk downloads with its own curl (`files/bin/curl`), built from source
by `build.sh`: one static program for Android 5.0 (API 21) and newer, for
armeabi-v7a and arm64-v8a, with OpenSSL, HTTP/2 (nghttp2) and HTTP/3
(ngtcp2 and nghttp3, on OpenSSL's QUIC interface).

    contrib/curl/build.sh /path/to/android-ndk-r28c [work folder]

It downloads curl, OpenSSL, nghttp2, nghttp3, ngtcp2 and the certificate list at the
versions it names, checks each against the SHA-256 its project publishes
(curl's against its GitHub release), and puts the programs in
`app/src/main/assets/bin/arm/curl` and `arm_64/curl`.

Names
-----

curl looks names up by itself, by DNS over HTTPS (`--doh-url`, which `cli.sh`
passes in `tls_get`): first Cloudflare at `https://1.1.1.1/dns-query`, and
Quad9 at `https://9.9.9.9/dns-query` when that does not answer within 15
seconds; the server that answered is used for the rest of the run. Both are
addressed by number, so nothing has to be looked up first, and their
certificates are checked against the list below like any other server's.
A static program cannot use Android's own name lookup: on Android 8 and
newer it finds a DNS server only when one answers on the phone itself (the
container's Pi-hole, while the container runs), and on Android 5 to 7 it
does not understand the system's answers. Downloads therefore do not go
through the phone's or the network's DNS settings (a Pi-hole, Private DNS),
and need either 1.1.1.1 or 9.9.9.9 to be reachable.

Certificates
------------

curl trusts one list only: Mozilla's certificates as curl.se publishes them
(`cacert.pem`), which the app ships in `app/src/main/assets/env/etc/cacert.pem`
and installs as `files/etc/cacert.pem`. It is built with that file as its
only default (`--with-ca-bundle`, `--without-ca-path`,
`--without-ca-fallback`), and `cli.sh` passes it with `--cacert`. Android's
certificates are not used: on an older Android they are years out of date.

`cli.sh` keeps the list current (`cacerts_update`): once per `trixie`
command, before its first download, it fetches the SHA-256 curl.se publishes
for its current list (`https://curl.se/ca/cacert.pem.sha256`), checked
against the list the app has. When that has changed it downloads the new
list, and keeps it only if it matches that SHA-256 and holds certificates.
A release of the app ships the list of its build date (`CACERT_DATE` in
`build.sh`).

`cli.sh` also renews the list when the container starts, in the background
and at most once a month (`cacerts_renew`; `files/etc/cacert.checked` is the
time of the last check that reached curl.se), so that a phone in use renews
it long before its certificates stop being used. A list from November 2026
reaches curl.se through Let's Encrypt's ISRG Root X1 until September 2032 at
the latest (the cross-signed Root YR in curl.se's chain expires then);
renewing brings in the newer roots years before that.

If the list is ever too old to reach curl.se, put a current one in place by
hand. Debian's `ca-certificates` package (`apt install --reinstall
ca-certificates` in the container, which apt checks by Debian's signatures)
gives one in `/etc/ssl/certs/ca-certificates.crt`; or download `cacert.pem`
from curl.se on any computer and check its SHA-256. Copy it over
`files/etc/cacert.pem`, as root; README.md, "Certificates for downloads",
gives the commands.
