#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3

# motd_text: the line a shell opens with, "Debian GNU/Linux 13.8 [Trixie.apk
# on Android 10, Fire HD 8]".
motd_text()
{
    # Build the Debian string from the chroot: the release number, or on
    # testing, whose debian_version is "forky/sid", the release's name.
    local version codename
    version=$(cat "${CHROOT_DIR}/etc/debian_version" 2>/dev/null)
    case "${version}" in
    *[0-9]*) ;;
    *)
        codename=$(sed -n 's/^VERSION_CODENAME=["'\'']*\([^"'\'']*\).*/\1/p' \
            "${CHROOT_DIR}/usr/lib/os-release" "${CHROOT_DIR}/etc/os-release" 2>/dev/null | head -n 1)
        # "forky" is shown as "Forky".
        [ -n "${codename}" ] &&
            version="$(printf '%s' "${codename}" | cut -c1 | tr '[:lower:]' '[:upper:]')$(printf '%s' "${codename}" | cut -c2-)"
        ;;
    esac
    linux_version="Debian GNU/Linux ${version}"

    android_version="$(getprop ro.build.version.release 2>/dev/null)"
    [ -z "$android_version" ] && android_version="$(getprop ro.build.version.release_or_codename 2>/dev/null)"
    android_sdk="$(getprop ro.build.version.sdk 2>/dev/null)"
    android_device="$(getprop ro.product.model 2>/dev/null)"

    # Build the Android segment (only if anything was found)
    android_info=""
    if [ -n "$android_version$android_sdk$android_device" ]; then
    android_info=" on Android"
        [ -n "$android_version" ] && android_info="${android_info} ${android_version}"
        [ -n "$android_device" ] && android_info="${android_info}, ${android_device}"
    fi
    printf '%s\n' "${linux_version} [Trixie.apk${android_info}]"
}

do_configure()
{
    msg ":: Configuring ${COMPONENT} ... "
    local motd
    motd=$(motd_text)
    rm -f "${CHROOT_DIR}/etc/motd"
    printf '%s\n' "$motd" > "${CHROOT_DIR}/etc/motd"
}

# At every start, and before "trixie shell" shows it, the line follows an
# upgrade of Debian (apt-forky-upgrade, a point release) or of Android. A motd
# the user wrote stays.
do_start()
{
    local motd have
    have=$(cat "${CHROOT_DIR}/etc/motd" 2>/dev/null)
    case "${have}" in
    "Debian GNU/Linux "*" [Trixie.apk"*"]") ;;
    *) return 0 ;;
    esac
    motd=$(motd_text)
    [ "${motd}" = "${have}" ] || printf '%s\n' "${motd}" > "${CHROOT_DIR}/etc/motd"
    return 0
}
return 0
