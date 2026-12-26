#!/bin/bash
################################################################################
#
# Trixie.apk CLI
# (C) 2012-2019 Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
################################################################################

VERSION="2.0.6"
CURL="/data/data/com.desktopecho.trixie/files/bin/curl"
setenforce 0 &> /dev/null
# Android gives an app in the background a timer slack of tens of
# milliseconds (40 on a moto e20), and every process started from it,
# the container's included, inherited it: a timed wait could end that much
# late, and Vulkan through the renderer, which waits on it for every frame,
# ran at a quarter of its rate. The kernel's own 50 microseconds again, for
# this shell and all it starts (/proc/PID/timerslack_ns is Linux 4.6's).
[ -w "/proc/$$/timerslack_ns" ] && echo 50000 > "/proc/$$/timerslack_ns" 2>/dev/null

################################################################################
# Common
################################################################################

msg()
{
    echo "$@"
}

is_ok()
{
    if [ $? -eq 0 ]; then
        if [ -n "$2" ]; then
            msg "$2"
        fi
        return 0
    else
        if [ -n "$1" ]; then
            msg "$1"
        fi
        return 1
    fi
}

# The certificates curl trusts: Trixie.apk's own list, Mozilla's as curl.se
# publishes it (assets/env/etc/cacert.pem, contrib/curl/build.sh), kept
# current by cacerts_update. Android's certificates are not used.
CACERT_URL="https://curl.se/ca/cacert.pem"

# cacert: where the list is (ENV_DIR is known only once the script runs).
cacert()
{
    echo "${ENV_DIR}/etc/cacert.pem"
}

# The DNS over HTTPS servers curl looks names up with: Cloudflare, then
# Quad9, each at its address, so that no name has to be looked up first.
DOH_URLS="https://1.1.1.1/dns-query https://9.9.9.9/dns-query"
# the one of them that answered, kept for the rest of the run
DOH_URL=""

# tls_get URL [CURL OPTIONS...]: curl, checking the server's certificate
# against the list.
# curl is a static program, which cannot use Android's name lookup: on
# Android 8 and newer it found no DNS server unless one answered on the phone
# itself (the container's Pi-hole), so with the container stopped, at a
# first install or a deploy, it could not look up github.com, and on Android
# 5 to 7 it did not understand the system's answers. So curl looks every name
# up itself, by DNS over HTTPS, and needs nothing of Android's for it; the
# servers' certificates are checked against the list as any other's. Until
# one of DOH_URLS has answered, a name the first cannot give, or not within
# 15 seconds, is asked of the next; the one that answered is kept (DOH_URL),
# so that a download's retries do not wait on a server that cannot be
# reached.
tls_get()
{
    local url="$1" err="${TEMP_DIR}/curl.err.$$" doh rc=6
    shift
    [ -d "${TEMP_DIR}" ] || mkdir -p "${TEMP_DIR}"
    for doh in ${DOH_URL:-${DOH_URLS}}
    do
        "$CURL" --cacert "$(cacert)" -fsSL --connect-timeout 15 \
            --doh-url "${doh}" "$@" "${url}" 2>"${err}"
        rc=$?
        if ! grep -q -e "Could not resolve host" -e "Resolving timed out" "${err}"; then
            DOH_URL="${doh}"
            break
        fi
    done
    [ ${rc} -eq 0 ] || cat "${err}" >&2
    rm -f "${err}"
    return ${rc}
}

# cacerts_update: replaces the list with curl.se's current one when that has
# changed, once per run. The new list must match the SHA-256 curl.se
# publishes for it and hold certificates; else the list stays as it is.
# Returns 0 when the list is current, 1 when curl.se could not be asked or
# its new list was not taken.
cacerts_update()
{
    local sum new="${TEMP_DIR}/cacert.pem.new"
    [ -z "${CACERTS_CHECKED}" ] || return 0
    CACERTS_CHECKED=1
    sum=$(tls_get "${CACERT_URL}.sha256" --max-time 30 | cut -d' ' -f1)
    case "${sum}" in
    [0-9a-f]*) [ "${#sum}" -eq 64 ] || return 1 ;;
    *) return 1 ;;
    esac
    [ "$(sha256sum "$(cacert)" | cut -d' ' -f1)" != "${sum}" ] || return 0
    mkdir -p "${TEMP_DIR}"
    if tls_get "${CACERT_URL}" --max-time 120 -o "${new}" &&
        [ "$(sha256sum "${new}" | cut -d' ' -f1)" = "${sum}" ] &&
        [ "$(grep -c 'BEGIN CERTIFICATE' "${new}")" -ge 100 ]; then
        mv -f "${new}" "$(cacert)"
        msg "Updated the certificate list from curl.se"
        return 0
    fi
    rm -f "${new}"
    return 1
}

# cacerts_renew: at a start, renews the list in the background when it was
# last checked a month ago or more, so that a phone in use renews it long
# before its certificates expire (cacert.checked: the last check that reached
# curl.se). Nothing of it holds up the start or its output.
cacerts_renew()
{
    local stamp="${ENV_DIR}/etc/cacert.checked"
    if [ -f "${stamp}" ] && [ -z "$(find "${stamp}" -mtime +29 2>/dev/null)" ]; then
        return 0
    fi
    # exec inside the subshell: BusyBox's shell would otherwise keep copies of
    # the old descriptors, the start's output among them, while it runs.
    ( exec >/dev/null 2>&1 3>&- </dev/null; cacerts_update && touch "${stamp}" ) &
}

# fetch URL [CURL OPTIONS...]: tls_get, with a current certificate list.
fetch()
{
    cacerts_update
    tls_get "$@"
}

# release_api URL: the GitHub API address of the release that a download
# address is in (https://github.com/OWNER/REPO/releases/download/TAG/NAME, or
# .../releases/latest/download/NAME); nothing for any other address.
release_api()
{
    echo "$1" | sed -n \
        -e 's|^https://github\.com/\([^/]*\)/\([^/]*\)/releases/latest/download/[^/]*$|https://api.github.com/repos/\1/\2/releases/latest|p' \
        -e 's|^https://github\.com/\([^/]*\)/\([^/]*\)/releases/download/\([^/]*\)/[^/]*$|https://api.github.com/repos/\1/\2/releases/tags/\3|p'
}

# release_asset API NAME: prints the download address, the SHA-256 and the
# size in bytes that the release at API publishes for its file NAME, or
# nothing.
release_asset()
{
    fetch "$1" --retry 5 --retry-delay 3 | tr ',' '\n' | awk -v want="$2" '
        /"name"[ \t]*:/ { v = $0; sub(/^.*"name"[ \t]*:[ \t]*"/, "", v); sub(/".*$/, "", v); name = v }
        /"digest"[ \t]*:/ && name == want { v = $0; sub(/^.*"sha256:/, "", v); sub(/".*$/, "", v); digest = v }
        /"size"[ \t]*:/ && name == want { v = $0; sub(/^.*"size"[ \t]*:[ \t]*/, "", v); sub(/[^0-9].*$/, "", v); size = v }
        /"browser_download_url"[ \t]*:/ && name == want { v = $0; sub(/^.*"browser_download_url"[ \t]*:[ \t]*"/, "", v); sub(/".*$/, "", v); url = v }
        END { if (url != "" && digest ~ /^[0-9a-f]+$/ && length(digest) == 64) print url, digest, size + 0 }'
}

# release_image [32]: this release's image (versionName from ${ENV_DIR}/version).
release_image()
{
    local version
    version=$(cut -d- -f1 "${ENV_DIR}/version" 2>/dev/null)
    [ -n "${version}" ] || return 1
    echo "https://github.com/DesktopECHO/trixie.apk/releases/download/${version}/trixie$1.tar.xz"
}

# trusted_digest URL: SHA-256 of this release's images. Update both for each
# release; a stale one makes the install fail.
trusted_digest()
{
    case "$1" in
    "$(release_image)")
        echo 60534ce62c2f38d29c8e3bd1689bc105193b4db335b74bfbe9b79ec96537fefc ;;
    "$(release_image 32)")
        echo 8effe4ed8415081cf05903c8a86e01065bb9201f3f55dc9e1b5ba999cb0dcad8 ;;
    esac
}

# current_image URL: an older release's image becomes this release's; other
# paths are kept.
current_image()
{
    case "$1" in
    https://github.com/DesktopECHO/trixie.apk/releases/latest/download/trixie.tar.xz|\
    https://github.com/DesktopECHO/trixie.apk/releases/download/*/trixie.tar.xz)
        release_image || echo "$1" ;;
    https://github.com/DesktopECHO/trixie.apk/releases/latest/download/trixie32.tar.xz|\
    https://github.com/DesktopECHO/trixie.apk/releases/download/*/trixie32.tar.xz)
        release_image 32 || echo "$1" ;;
    *)
        echo "$1" ;;
    esac
}

# download_image URL FILE: downloads the image at URL (the Source path) to
# FILE, under a bar that the marks fill as the download goes: the bar is the
# same length for every image, whatever its size, which the release (or the
# server's answer) tells. Without a size there is no bar, and a mark per
# 10 MB. The image this Trixie.apk sets by itself must have the SHA-256 the
# app knows for it (trusted_digest): the install stops, before the download
# when the release publishes another one, and an image that does not match
# is removed, never unpacked. Another image of a GitHub release, one the
# user chose, is checked against the SHA-256 the release publishes for it;
# from anywhere else, only the server's certificate is checked, as nothing
# publishes a checksum.
download_image()
{
    local source="$1" file="$2" api name asset url digest="" trusted got pid size marks=0 shown=0
    local total=0 width=37 step head="${TEMP_DIR}/download.head.$$"
    name="${source##*/}"
    url="${source}"
    trusted=$(trusted_digest "${source}")
    api=$(release_api "${source}")
    if [ -n "${api}" ]; then
        asset=$(release_asset "${api}" "${name}")
        if [ -z "${asset}" ]; then
            msg "E: the release has no ${name}"
            return 1
        fi
        url="${asset%% *}"; digest="${asset#* }"
        total="${digest#* }"; digest="${digest% *}"
    fi
    if [ -n "${trusted}" ]; then
        if [ -n "${digest}" ] && [ "${digest}" != "${trusted}" ]; then
            msg "E: ${name} is not the image this Trixie.apk was made for: the release publishes the SHA-256 ${digest}, not ${trusted}. Nothing was downloaded."
            return 1
        fi
        digest="${trusted}"
    fi
    rm -f "${file}"
    # One byte first, without retries: it follows the address to the server
    # that has the file, which tells the file's size when the release does
    # not.
    fetch "${url}" -r 0-0 -o /dev/null -D "${head}" 2>/dev/null
    # "Content-Range: bytes 0-0/SIZE", of the last server asked
    case "${total}" in
    ""|0|*[!0-9]*)
        total=$(tr -d '\r' < "${head}" 2>/dev/null |
            sed -n 's|^[Cc]ontent-[Rr]ange: *bytes *0-0/\([0-9][0-9]*\)$|\1|p' | tail -n 1)
    ;;
    esac
    rm -f "${head}"
    case "${total}" in ""|*[!0-9]*) total=0 ;; esac
    if [ "${total}" -ge "${width}" ]; then
        # the bytes of one mark, and the bar the marks fill
        step=$(( total / width ))
        msg "[—————————————————————————————————————]"
    else
        total=0; step=$(( 10*1024*1024 ))
    fi
    msg -n " "
    fetch "${url}" --continue-at - --http3 --retry 20 --retry-delay 5 --retry-max-time 0 \
        --retry-all-errors -o "${file}" &
    pid=$!
    while kill -0 "${pid}" 2>/dev/null; do
        sleep 5
        if [ -f "${file}" ]; then
            size=$(stat -c %s "${file}" 2>/dev/null)
            marks=$(( ${size:-0} / step ))
            [ "${total}" -eq 0 ] || [ "${marks}" -le "${width}" ] || marks=${width}
            while [ "${shown}" -lt "${marks}" ]; do
                printf '#'
                shown=$((shown + 1))
            done
        fi
    done
    wait "${pid}" || { msg " "; msg "E: the download failed"; rm -f "${file}"; return 1; }
    # the whole file is there: the bar is full
    if [ "${total}" -gt 0 ]; then
        while [ "${shown}" -lt "${width}" ]; do
            printf '#'
            shown=$((shown + 1))
        done
    fi
    msg " "
    [ -n "${digest}" ] || return 0
    msg -n "Checking the download ... "
    got=$(sha256sum "${file}" | cut -d' ' -f1)
    if [ "${got}" != "${digest}" ]; then
        msg "fail"
        if [ -n "${trusted}" ]; then
            msg "E: ${name} is not the image this Trixie.apk was made for: its SHA-256 is ${got:-unknown}, not ${trusted}. The download was removed and nothing was installed."
        else
            msg "E: ${name} does not match the SHA-256 the release publishes"
        fi
        rm -f "${file}"
        return 1
    fi
    msg "done"
}

get_platform()
{
    local arch="$1"
    if [ -z "${arch}" ]; then
        arch=$(uname -m)
    fi
    case "${arch}" in
    arm64|aarch64)
        echo "arm_64"
    ;;
    arm*)
        echo "arm"
    ;;
    x86_64|amd64)
        echo "x86_64"
    ;;
    i[3-6]86|x86)
        echo "x86"
    ;;
    *)
        echo "unknown"
    ;;
    esac
}

get_uuid()
{
    cat /proc/sys/kernel/random/uuid
}

multiarch_support()
{
    if [ -d "/proc/sys/fs/binfmt_misc" ]; then
        return 0
    else
        return 1
    fi
}

selinux_inactive()
{
    if [ -e "/sys/fs/selinux/enforce" ]; then
        return $(cat /sys/fs/selinux/enforce)
    else
        return 0
    fi
}

loop_support()
{
    if [ -n "$(losetup -f)" ]; then
        return 0
    else
        return 1
    fi
}

user_home()
{
    [ -e "${CHROOT_DIR}/etc/passwd" ] || return 1
    local user_name="$1"
    [ -n "${user_name}" ] || return 1
    echo $(grep -m1 "^${user_name}:" "${CHROOT_DIR}/etc/passwd" | awk -F: '{print $6}')
}

user_shell()
{
    [ -e "${CHROOT_DIR}/etc/passwd" ] || return 1
    local user_name="$1"
    [ -n "${user_name}" ] || return 1
    echo $(grep -m1 "^${user_name}:" "${CHROOT_DIR}/etc/passwd" | awk -F: '{print $7}')
}

is_mounted()
{
    local mount_point="$1"
    [ -n "${mount_point}" ] || return 1
    if $(grep -q " ${mount_point%/} " /proc/mounts); then
        return 0
    else
        return 1
    fi
}

is_archive()
{
    local src="$1"
    [ -n "${src}" ] || return 1
    if [ -z "${src##*gz}" -o -z "${src##*bz2}" -o -z "${src##*xz}" ]; then
        return 0
    fi
    return 1
}

get_pids()
{
    local pid pidfile pids
    for pid in $*
    do
        pidfile="${CHROOT_DIR}${pid}"
        if [ -e "${pidfile}" ]; then
            pid=$(cat "${pidfile}")
        fi
        if [ -e "/proc/${pid}" ]; then
            pids="${pids} ${pid}"
        fi
    done
    if [ -n "${pids}" ]; then
        echo ${pids}
        return 0
    else
        return 1
    fi
}

is_started()
{
    get_pids $* >/dev/null
}

is_stopped()
{
    is_started $*
    test $? -ne 0
}

remove_files()
{
    local item target
    for item in $*
    do
        target="${CHROOT_DIR}${item}"
        if [ -e "${target}" ]; then
            rm -f "${target}"
        fi
    done
    return 0
}

make_dirs()
{
    local item target
    for item in $*
    do
        target="${CHROOT_DIR}${item}"
        if [ -d "${target%/*}" -a ! -d "${target}" ]; then
            mkdir "${target}"
        fi
    done
    return 0
}

# chroot_shell COMMAND: runs an interactive COMMAND (one string) on a terminal
# that it controls, which a shell needs for job control (Ctrl-Z, fg, bg).
# This process has the terminal open but does not always control it: Magisk's
# su starts a root program in a session of its own, where bash says "cannot
# set terminal process group" and "no job control in this shell"; KernelSU's
# su keeps the session. Without a controlling terminal, give the command a
# new one ("script" makes it and passes everything through).
chroot_shell()
{
    if [ -t 0 ] && ! ( : < /dev/tty ) 2>/dev/null && [ -x /system/bin/sh ] &&
       command -v script >/dev/null 2>&1; then
        # "script" runs the command with $SHELL, which here names the
        # container's shell: a program Android does not have. It needs the
        # whole path of one that Android has.
        local shell="${SHELL}"
        SHELL=/system/bin/sh script -q -c "SHELL='${shell}'; export SHELL; $1" /dev/null
    else
        sh -c "$1"
    fi
}

# The words of a command as one line that a shell reads back as the same
# words, each in single quotes.
quote_words()
{
    local word line=""
    for word in "$@"
    do
        line="${line}${line:+ }'$(printf '%s' "${word}" | sed "s/'/'\\\\''/g")'"
    done
    printf '%s' "${line}"
}

# What runs a command in the container as root with the groups /etc/group
# gives root. Older Android kernels let a program open a socket only when it is
# in aid_inet or has CAP_NET_RAW, and some programs give that up as they start:
# ping said "socket: Permission denied" to a root with no groups. Nothing where
# the container has no setpriv, or no root in /etc/passwd yet.
root_groups()
{
    [ -x "${CHROOT_DIR}/usr/bin/setpriv" ] &&
        grep -q '^root:' "${CHROOT_DIR}/etc/passwd" 2>/dev/null &&
        echo "/usr/bin/setpriv --reuid 0 --init-groups"
}

# chroot_exec [-u USER] COMMAND...: without -u, runs COMMAND's words as given;
# with -u, "su -c" runs them as one line of the user's shell, so a single word
# can be a whole line ("pihole -up && ..."). Either way the command has the
# user's groups; without -u they are root's (root_groups).
chroot_exec()
{
    unset TMP TEMP TMPDIR LD_PRELOAD LD_DEBUG
    local path="${PATH}:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    if [ "$1" = "-u" ]; then
        local username="$2"
        shift 2
    fi
    case "${METHOD}" in
    chroot)
        if [ -n "${username}" ]; then
            if [ $# -gt 0 ]; then
                chroot "${CHROOT_DIR}" /bin/su - ${username} -c "$*"
            else
                chroot_shell "chroot '${CHROOT_DIR}' /bin/su - ${username}"
            fi
        elif [ $# -eq 0 ]; then
            PATH="${path}" chroot_shell "chroot '${CHROOT_DIR}' $(root_groups) '${SHELL:-/bin/sh}' -i"
        else
            # Each word as it was given: "sh -c 'a; b'" stays three words.
            PATH="${path}" chroot "${CHROOT_DIR}" $(root_groups) "$@"
        fi
    ;;
    proot)
        if [ -z "${PROOT_TMP_DIR}" ]; then
            export PROOT_TMP_DIR="${TEMP_DIR}"
        fi
        local mounts="-b /proc -b /dev -b /sys"
        if [ -n "${MOUNTS}" ]; then
            mounts="${mounts} -b ${MOUNTS// / -b }"
        fi
        local emulator
        if [ -n "${EMULATOR}" ]; then
            emulator="-q ${EMULATOR}"
        fi
        if [ -n "${username}" ]; then
            if [ $# -gt 0 ]; then
                proot -r "${CHROOT_DIR}" -w / ${mounts} ${emulator} -0 -l -e /bin/su - ${username} -c "$*"
            else
                proot -r "${CHROOT_DIR}" -w / ${mounts} ${emulator} -0 -l -e /bin/su - ${username}
            fi
        else
            PATH="${path}" proot -r "${CHROOT_DIR}" -w / ${mounts} ${emulator} -0 -l -e "$@"
        fi
    ;;
    esac
}

################################################################################
# Params
################################################################################

params_read()
{
    local conf_file="$1"
    [ -e "${conf_file}" ] || return 1
    local item key val
    while read item
    do
        key=$(echo ${item} | grep -o '^[0-9A-Z_]\{1,32\}')
        val=${item#${key}=}
        if [ -n "${key}" ]; then
            eval ${key}="${val}"
            if [ -n "${OPTLST##* ${key} *}" ]; then
                OPTLST="${OPTLST}${key} "
            fi
        fi
    done < ${conf_file}
}

params_write()
{
    local conf_file="$1"
    [ -n "${conf_file}" ] || return 1
    echo "# ${conf_file##*/} $(date '+%F %R')" > ${conf_file}
    local key val
    for key in ${OPTLST}
    do
        eval "val=\$${key}"
        if [ -n "${key}" -a -n "${val}" ]; then
            echo "${key}=\"${val}\"" >> ${conf_file}
        fi
    done
}

params_parse()
{
    OPTIND=1
    if [ $# -gt 0 ] ; then
        local item key val
        for item in "$@"
        do
            key=$(expr "${item}" : '--\([0-9a-z-]\{1,32\}=\{0,1\}\)' | sed 'y/-abcdefghijklmnopqrstuvwxyz/_ABCDEFGHIJKLMNOPQRSTUVWXYZ/')
            if [ -n "${key##*=*}" ]; then
                val="true"
            else
                key=${key%*=}
                val=$(expr "${item}" : '--[0-9a-z-]\{1,32\}=\(.*\)')
            fi
            if [ -n "${key}" ]; then
                eval ${key}=\"${val}\"
                let OPTIND=OPTIND+1
                if [ -n "${OPTLST##* ${key} *}" ]; then
                    OPTLST="${OPTLST}${key} "
                fi
            fi
        done
    fi
    #echo ${OPTLST} | tr ' ' '\n' | awk '!x[$0]++'
}

params_check()
{
    local params_list="$@"
    local key val params_lost
    for key in ${params_list}
    do
        eval "val=\$${key}"
        if [ -z "${val}" ]; then
            params_lost="${params_lost} ${key}"
        fi
    done
    if [ -n "${params_lost}" ]; then
        msg "Missing parameters:${params_lost}"
        return 1
    fi
    return 0
}


################################################################################
# Configs
################################################################################

config_which()
{
    local conf_file="$1"
    if [ -n "${conf_file}" ]; then
        if [ -n "${conf_file##*/*}" ]; then
            conf_file="${CONFIG_DIR}/${conf_file}.conf"
        fi
        echo "${conf_file}"
    fi
}

config_update()
{
    local source_conf="$1"; shift
    local target_conf="$1"; shift
    params_read "${source_conf}"
    params_parse "$@"
    params_write "${target_conf}"
}

config_list()
{
    local conf_file="$1"
    local conf
    for conf in $(ls "${CONFIG_DIR}/")
    do
        (
            unset DISTRIB ARCH SUITE INCLUDE
            . "${CONFIG_DIR}/${conf}"
            formated_desc=$(printf "%-15s %-10s %-10s %-10s %.30s\n" "${conf%.conf}" "${DISTRIB}" "${ARCH}" "${SUITE}" "${INCLUDE}")
            msg "${formated_desc}"
        )
    done
}

config_remove()
{
    local conf_file="$1"
    if [ -e "${conf_file}" ]; then
        rm -f "${conf_file}"
    else
        return 1
    fi
}

################################################################################
# Components
################################################################################

component_is_compatible()
{
    local target="$@"
    [ -n "${target}" ] || return 0
    local item
    for item in ${target}
    do
        case "${DISTRIB}:${ARCH}:${SUITE}" in
        ${item})
            return 0
        ;;
        esac
    done
    return 1
}

component_is_exclude()
{
    local component="$1"
    [ -n "${component}" ] || return 1
    for item in ${EXCLUDE_COMPONENTS}
    do
        case "${component}" in
        ${item}*)
            return 0
        ;;
        esac
    done
    return 1
}

component_depends()
{
    local components="$@"
    [ -n "${components}" ] || return 0
    local component conf_file TARGET DEPENDS
    for component in ${components}
    do
        component="${component%/}"
        # check deadlocks
        [ -z "${IGNORE_DEPENDS##* ${component} *}" ] && continue
        IGNORE_DEPENDS="${IGNORE_DEPENDS}${component} "
        # check component exist
        conf_file="${INCLUDE_DIR}/${component}/deploy.conf"
        [ -e "${conf_file}" ] || continue
        # read component variables
        eval $(grep -e '^TARGET=' -e '^DEPENDS=' "${conf_file}")
        # check compatibility
        if [ "${WITHOUT_CHECK}" != "true" ]; then
            component_is_compatible ${TARGET} || continue
        fi
        if [ "${REVERSE_DEPENDS}" = "true" ]; then
            # output
            echo ${component}
            # process depends
            component_depends ${DEPENDS}
        else
            # process depends
            component_depends ${DEPENDS}
            # output
            echo ${component}
        fi
    done
}

component_exec()
{
    local components="$@"
    if [ "${WITHOUT_DEPENDS}" != "true" ]; then
        components=$(IGNORE_DEPENDS=" " component_depends ${components})
    fi
    [ -n "${components}" ] || return 1
    (set -e
        for COMPONENT in ${components}
        do
            COMPONENT_DIR="${INCLUDE_DIR}/${COMPONENT}"
            [ -d "${COMPONENT_DIR}" ] || continue
            unset NAME DESC TARGET PARAMS DEPENDS EXTENDS
            TARGET='*:*:*'
            # read config
            . "${COMPONENT_DIR}/deploy.conf"
            # default functions
            do_install() { return 0; }
            do_configure() { return 0; }
            do_start() { return 0; }
            do_stop() { return 0; }
            do_status() { return 0; }
            do_help() { return 0; }
            # load extends
            for component in ${EXTENDS} ${COMPONENT}
            do
                if [ -e "${INCLUDE_DIR}/${component}/deploy.sh" ]; then
                    . "${INCLUDE_DIR}/${component}/deploy.sh"
                fi
            done
            # exclude components
            component_is_exclude ${COMPONENT} && continue
            # check parameters
            [ "${WITHOUT_CHECK}" != "true" ] && params_check ${PARAMS}
            # exec action
            [ "${DEBUG_MODE}" = "true" ] && msg "## ${COMPONENT} : ${DO_ACTION}"
            set +e
            eval ${DO_ACTION} || exit 1
            set -e
        done
    exit 0)
    is_ok || return 1
}

component_list()
{
    local components="$@"
    local component output DESC
    if [ -z "${components}" ]; then
        components=$(cd "${INCLUDE_DIR}" && find . -type f -name "deploy.conf" | while read f
            do
                component="${f%/*}"
                component="${component#*/}"
                echo "${component}"
            done)
    fi
    components=$(IGNORE_DEPENDS=" " component_depends ${components} | sort)
    for component in $components
    do
        # output
        DESC=''
        eval $(grep '^DESC=' "${INCLUDE_DIR}/${component}/deploy.conf")
        output=$(printf "%-30s %.49s\n" "${component}" "${DESC}")
        msg "${output}"
    done
}

component_dir() {
    echo "${INCLUDE_DIR}/$1"
}

################################################################################
# Containers
################################################################################

container_mounted()
{
    if [ "${METHOD}" = "chroot" ]; then
        is_mounted "${CHROOT_DIR}"
    else
        return 0
    fi
}

# container_running: the container's init runs (its socket is there), or a
# program of an earlier start still has the container as its root.
container_running()
{
    [ "${METHOD}" = "chroot" ] || return 1
    is_mounted "${CHROOT_DIR}" || return 1
    [ -S "${CHROOT_DIR}/run/initd.sock" ] && return 0
    ls -l /proc/[0-9]*/root 2>/dev/null | grep -q " -> ${CHROOT_DIR%/}\$"
}

fs_check()
{
    if is_mounted "${CHROOT_DIR}"; then
        return 1
    fi
    local checkfs=$(which e2fsck)
    if [ -z "${checkfs}" ]; then
        return 1
    fi
    case "${TARGET_TYPE}" in
    file|partition)
        ${checkfs} -p "${TARGET_PATH}" >/dev/null
        return 0
    ;;
    esac
    return 1
}

mount_part()
{
    case "$1" in
    root)
        msg -n "/ ... "
        if ! is_mounted "${CHROOT_DIR}" ; then
            [ -d "${CHROOT_DIR}" ] || mkdir -p "${CHROOT_DIR}"
            local mnt_opts
            [ -d "${TARGET_PATH}" ] && mnt_opts="bind" || mnt_opts="rw,relatime"
            mount -o ${mnt_opts} "${TARGET_PATH}" "${CHROOT_DIR}" &&
            mount -o remount,exec,suid,dev "${CHROOT_DIR}"
            is_ok "fail" "done" || return 1
        else
            # Mounted already, but maybe as a copy in this mount namespace of
            # a mount made in another (Android gives each app its own): a
            # bind mount of /data starts as nosuid and nodev, and a remount
            # in the other namespace does not reach the copy. Without suid,
            # Chromium's sandbox cannot start and Chromium does not open.
            mount -o remount,exec,suid,dev "${CHROOT_DIR}"
            msg "skip"
        fi
        # What is mounted in the container stays in this mount namespace.
        # /data is shared with the namespaces of Android's apps and of other
        # root shells, and so is a bind mount of it: each mount below was
        # copied into them, where it stayed when a namespace it came from
        # ended (Android's folders 23 times over after a day of restarts),
        # and on a kernel before 4.6 copying it can crash the device
        # (propagate_one, CVE-2016-4581). Only while nothing is mounted in it:
        # copies made before stay when it is made private under them.
        is_mounted "${CHROOT_DIR%/}/proc" || mount --make-private "${CHROOT_DIR}" 2>/dev/null
    ;;
    run)
        # An empty /run at every start, as on a system that was booted. In
        # the image's own folder, the pid files, sockets and locks of a start
        # that did not end cleanly would still be there at the next one.
        local target="${CHROOT_DIR}/run"
        if [ -L "${target}" ]; then
            return 0
        fi
        msg -n "/run ... "
        if ! is_mounted "${target}" ; then
            [ -d "${target}" ] || mkdir -p "${target}"
            mount -o rw,nosuid,nodev,mode=755 -t tmpfs tmpfs "${target}"
            is_ok "fail" "done"
        else
            msg "skip"
        fi
    ;;
    proc)
        msg -n "/proc ... "
        local target="${CHROOT_DIR}/proc"
        if ! is_mounted "${target}" ; then
            [ -d "${target}" ] || mkdir -p "${target}"
            mount -t proc proc "${target}"
            is_ok "fail" "done"
        else
            msg "skip"
        fi
    ;;
    sys)
        msg -n "/sys ... "
        local target="${CHROOT_DIR}/sys"
        if ! is_mounted "${target}" ; then
            [ -d "${target}" ] || mkdir -p "${target}"
            mount -t sysfs sys "${target}"
            is_ok "fail" "done"
        else
            msg "skip"
        fi
    ;;
    dev)
        msg -n "/dev ... "
        local target="${CHROOT_DIR}/dev"
        if ! is_mounted "${target}" ; then
            [ -d "${target}" ] || mkdir -p "${target}"
            mount -o bind /dev "${target}"
            is_ok "fail" "done"
            # or /dev/pts below is mounted a second time on Android's own
            mount --make-private "${target}" 2>/dev/null
        else
            msg "skip"
        fi
    ;;
    shm)
        msg -n "/dev/shm ... "
        if ! is_mounted "/dev/shm" ; then
            [ -d "/dev/shm" ] || mkdir -p /dev/shm
            mount -o rw,nosuid,nodev,mode=1777 -t tmpfs tmpfs /dev/shm
        fi
        local target="${CHROOT_DIR}/dev/shm"
        if ! is_mounted "${target}" ; then
            mount -o bind /dev/shm "${target}"
            is_ok "fail" "done"
        else
            msg "skip"
        fi
    ;;
    pts)
        msg -n "/dev/pts ... "
        if ! is_mounted "/dev/pts" ; then
            [ -d "/dev/pts" ] || mkdir -p /dev/pts
            mount -o rw,nosuid,noexec,gid=5,mode=620,ptmxmode=000 -t devpts devpts /dev/pts
        fi
        local target="${CHROOT_DIR}/dev/pts"
        if ! is_mounted "${target}" ; then
            mount -o bind /dev/pts "${target}"
            is_ok "fail" "done"
        else
            msg "skip"
        fi
    ;;
    fd)
        if [ ! -e "/dev/fd" -o ! -e "/dev/stdin" -o ! -e "/dev/stdout" -o ! -e "/dev/stderr" ]; then
            msg -n "/dev/fd ... "
            [ -e "/dev/fd" ] || ln -s /proc/self/fd /dev/
            [ -e "/dev/stdin" ] || ln -s /proc/self/fd/0 /dev/stdin
            [ -e "/dev/stdout" ] || ln -s /proc/self/fd/1 /dev/stdout
            [ -e "/dev/stderr" ] || ln -s /proc/self/fd/2 /dev/stderr
            is_ok "fail" "done"
        fi
    ;;
    tty)
        if [ ! -e "/dev/tty0" ]; then
            msg -n "/dev/tty ... "
            ln -s /dev/null /dev/tty0
            is_ok "fail" "done"
        fi
    ;;
    tun)
        if [ ! -e "/dev/net/tun" ]; then
            msg -n "/dev/net/tun ... "
            [ -d "/dev/net" ] || mkdir -p /dev/net
            mknod /dev/net/tun c 10 200
            is_ok "fail" "done"
        fi
    ;;
    binfmt_misc)
        multiarch_support || return 0
        local binfmt_dir="/proc/sys/fs/binfmt_misc"
        if ! is_mounted "${binfmt_dir}" ; then
            msg -n "${binfmt_dir} ... "
            mount -t binfmt_misc binfmt_misc "${binfmt_dir}"
            is_ok "fail" "done"
        fi
    ;;
    esac

    return 0
}

container_mount()
{
    [ "${METHOD}" = "chroot" ] || return 0

    if [ $# -eq 0 ]; then
        container_mount root run proc sys dev shm pts fd tty tun binfmt_misc
        return $?
    fi

    params_check TARGET_PATH || return 1

    msg -n "Checking file system ... "
    fs_check
    is_ok "skip" "done"

    msg "Mounting the container: "
    local item
    for item in $*
    do
        mount_part ${item} || return 1
    done

    return 0
}

# mount_holders MOUNT-POINT: names the processes that keep a mount busy, by
# their working directory, root, program, open files or mapped files.
mount_holders()
{
    local mnt="${1%/}"
    local dir pid name found=0
    for dir in /proc/[0-9]*
    do
        pid="${dir#/proc/}"
        if ls -l "${dir}/cwd" "${dir}/root" "${dir}/exe" "${dir}/fd" 2>/dev/null |
               grep -q -e " -> ${mnt}\$" -e " -> ${mnt}/" ||
           grep -q " ${mnt}/" "${dir}/maps" 2>/dev/null; then
            name=$(tr '\0' ' ' < "${dir}/cmdline" 2>/dev/null | cut -c1-60)
            [ -n "${name}" ] || name=$(cat "${dir}/comm" 2>/dev/null)
            msg "    held by process ${pid}: ${name}"
            found=1
        fi
    done
    if [ ${found} -eq 0 ]; then
        msg "    no process holds it: something is mounted below it, or the process is in another mount namespace"
    fi
}

container_umount()
{
    params_check TARGET_PATH || return 1
    container_mounted || { msg "The container is not mounted." ; return 0; }

    msg -n "Release resources ... "
    local is_release=0
    # BusyBox's lsof prints the process's number first, another one its name
    # (its own line starts with "lsof" then).
    local pids=$(lsof | awk -v dir="${CHROOT_DIR%/}" '
        $1 == "lsof" { full = 1 }
        index($0, dir) { n++; first[n] = $1; second[n] = $2 }
        END { for (i = 1; i <= n; i++) print (full ? second[i] : first[i]) }' | uniq)
    pids=$(get_pids ${pids})
    if [ -n "${pids}" ]; then
        kill -9 ${pids} 2>/dev/null
    fi
    # kill fails for a process that ended by itself after lsof listed it, as
    # the services do while the container stops: only a process that is still
    # running a moment after the kill is a failure. A killed process waiting
    # for its parent to collect it (state Z) has ended.
    local pid state alive=""
    for i in 1 2 3
    do
        alive=""
        for pid in ${pids}
        do
            state=$(sed 's/.*) //' "/proc/${pid}/stat" 2>/dev/null | cut -c1)
            [ -n "${state}" ] && [ "${state}" != "Z" ] && alive="${alive} ${pid}"
        done
        [ -z "${alive}" ] && break
        sleep 1
    done
    if [ -z "${alive}" ]; then
        msg "done"
    else
        msg "fail"
        for pid in ${alive}
        do
            msg "    still running: ${pid} $(cat /proc/${pid}/comm 2>/dev/null)"
        done
    fi

    msg "Unmounting partitions: "
    local is_mnt=0
    local mask
    for mask in '.*' '*'
    do
        local parts=$(cat /proc/mounts | awk '{print $2}' | grep "^${CHROOT_DIR%/}/${mask}$" | sort -r)
        local part
        for part in ${parts}
        do
            local part_name=$(echo ${part} | sed "s|^${CHROOT_DIR%/}/*|/|g")
            msg -n "${part_name} ... "
            # A process that was just killed can keep the mount busy for a
            # moment, so only the last try reports an error.
            local umounted=1
            for i in 1 2 3 4 5
            do
                if umount ${part} 2>/dev/null; then
                    umounted=0
                    break
                fi
                sleep 1
            done
            if [ ${umounted} -eq 0 ]; then
                msg "done"
            else
                msg "fail"
                umount ${part}
                mount_holders "${part}"
            fi
            is_mnt=1
        done
    done
    [ "${is_mnt}" -eq 1 ]; is_ok " ...nothing mounted"

    local loop=$(losetup -a | grep "${TARGET_PATH%/}" | awk -F: '{print $1}')
    if [ -n "${loop}" ]; then
        msg -n "Disassociating loop device ... "
        losetup -d "${loop}"
        is_ok "fail" "done"
    fi

    return 0
}

# An install that is under way or was cut short (the phone restarted, the
# download failed) leaves a file system that is not whole, which must not be
# started. install_begin notes it just before the old container goes, in a
# file of the profile's beside the scripts: the installation path, and this
# process, by which the app tells an install under way from one cut short.
# install_end takes the note away when everything of that install is done and
# written to storage. A note for another installation path does not count.
install_note()
{
    echo "${ENV_DIR}/unfinished-${PROFILE}"
}

install_begin()
{
    printf '%s\n%s\n' "${TARGET_PATH}" "$$" > "$(install_note)" || return 1
    sync
}

install_end()
{
    # only its own: a deploy of single components does not complete an install
    [ "$(sed -n 2p "$(install_note)" 2>/dev/null)" = "$$" ] || return 0
    sync
    rm -f "$(install_note)"
}

install_unfinished()
{
    [ -f "$(install_note)" ] &&
        [ "$(sed -n 1p "$(install_note)")" = "${TARGET_PATH}" ]
}

# One install or start of the container at a time. container_lock WHAT takes
# the lock, or says who has it and returns 1. The kernel ends the lock with
# the processes that have it open (descriptor 9), so none stays after a crash
# or a restart. What a start leaves running must not have it: it is started
# with 9>&-.
container_lock()
{
    local lock="${ENV_DIR}/container.lock"
    { touch "${lock}" && [ -w "${lock}" ]; } 2>/dev/null || return 0
    exec 9>>"${lock}"
    if flock -n 9; then
        echo "$1" > "${lock}"
        return 0
    fi
    exec 9>&-
    case "$(cat "${lock}")" in
    install) msg "Debian is being installed: wait until that is done." ;;
    *) msg "The container is being started: wait until that is done." ;;
    esac
    return 1
}

container_unlock()
{
    # for those that have it open too, if any
    { flock -u 9; } 2>/dev/null
    exec 9>&-
}

# local_network_allow: from Android 17 on, Android keeps every uid without its
# local network permission off the local network, and the container's uids are
# no apps that could have it: Pi-hole answered only on the phone itself.
# trixie-lan gives the uids below the apps' that permission in Android's table;
# apps keep the protection. Android empties the table when it starts, so this
# is part of every start. Says nothing on a phone without the protection, or
# where the uids have the permission already.
local_network_allow()
{
    local err rc
    [ -x "${ENV_DIR}/bin/trixie-lan" ] || return 0
    err=$("${ENV_DIR}/bin/trixie-lan" 2>&1)
    rc=$?
    case "${rc}" in
    0) msg "Giving the container the local network ... done" ;;
    1) ;;
    *)
        msg "Giving the container the local network ... fail"
        msg "    ${err}"
        msg "    Other devices may not reach the container's services."
    ;;
    esac
    return 0
}

container_start()
{
    container_mounted || { msg "The container is not mounted." ; return 1; }

    DO_ACTION='do_start'
    if [ $# -gt 0 ]; then
        component_exec "$@"
    else
        component_exec "${INCLUDE}"
    fi
    local status=$?
    cacerts_renew
    return ${status}
}

container_stop()
{
    container_mounted || { msg "The container is not mounted." ; return 1; }

    DO_ACTION='do_stop'
    if [ $# -gt 0 ]; then
        component_exec "$@"
    else
        component_exec "${INCLUDE}"
    fi
}

container_shell()
{
    container_mounted || container_mount || return 1

    # The core components make a container that is not running ready for
    # the command. One that runs has had their start, and a second one would
    # stop and start again what they keep running (the GPU's renderer, the
    # H.264 encoder) under the programs that use it: there only the motd is
    # brought up to date.
    DO_ACTION='do_start'
    if container_running; then
        component_exec core/motd
    else
        component_exec core
    fi

    USER="root"
    SHELL="$(user_shell $USER)"
    HOME="$(user_home $USER)"
    [ -n "${TERM}" ] || TERM="linux"
    [ -n "${PS1}" ] || PS1="\u@\h:\w\\$ "
    export USER SHELL HOME TERM PS1

    if [ -e "${CHROOT_DIR}/etc/motd" ]; then
        msg $(cat "${CHROOT_DIR}/etc/motd")
    fi

    # "shell -u USER CMD ARG..." runs its words as given, as without -u: su
    # takes the command as one line, so the words are quoted into it. A
    # single word stays a line of the user's shell.
    if [ "$1" = "-u" ] && [ $# -gt 3 ]; then
        local user="$2"
        shift 2
        set -- -u "${user}" "$(quote_words "$@")"
    fi

    chroot_exec "$@" 2>&1

    return $?
}

rootfs_import()
{
    local rootfs_file unpacked
    rootfs_file=$(current_image "$1")
    [ -n "${rootfs_file}" ] || return 1

    container_mounted || container_mount root || return 1

    case "${rootfs_file}" in
    *tar)
        msg -n "Importing rootfs from tar archive ... "
        if [ -e "${rootfs_file}" ]; then
            tar xf "${rootfs_file}" -C "${CHROOT_DIR}"
        elif [ -z "${rootfs_file##http*}" ]; then
            fetch "${rootfs_file}" | tar x -C "${CHROOT_DIR}"
        else
            msg "fail"; return 1
        fi
        is_ok "fail" "done" || return 1
    ;;
    *gz)
        if [ -e "${rootfs_file}" ]; then
            msg "Importing rootfs from tar.gz archive ... "
            tar xf "${rootfs_file}" -C "${CHROOT_DIR}"
        elif [ -z "${rootfs_file##http*}" ]; then
            msg "Downloading tar.gz archive ... "
            OUTFILE="/data/local/tmp/trixie.tar.gz"
            download_image "${rootfs_file}" "$OUTFILE" || return 1
            msg "Installing Trixie rootfs ... "
            # The archive goes once it is unpacked, or after a failure: it
            # is hundreds of megabytes. Whether tar worked is what counts.
            tar -xzf "$OUTFILE" -C "${CHROOT_DIR}"
            unpacked=$?
            rm -f "$OUTFILE"
            [ "${unpacked}" -eq 0 ]
        else
            msg "fail"; return 1
        fi
        is_ok "fail" "done" || return 1
    ;;
    *xz)
        if [ -e "${rootfs_file}" ]; then
            msg "Importing rootfs from tar.xz archive ... "
            tar xJf "${rootfs_file}" -C "${CHROOT_DIR}"
        elif [ -z "${rootfs_file##http*}" ]; then
            msg "Downloading tar.xz archive ... "
            OUTFILE="/data/local/tmp/trixie.tar.xz"
            download_image "${rootfs_file}" "$OUTFILE" || return 1
            msg "Installing Trixie rootfs ... "
            tar -xJf "$OUTFILE" -C "${CHROOT_DIR}"
            unpacked=$?
            rm -f "$OUTFILE"
            [ "${unpacked}" -eq 0 ]
        else
            msg "fail"; return 1
        fi
        is_ok "fail" "done" || return 1
    ;;
    *bz2)
        msg -n "Importing rootfs from tar.bz2 archive ... "
        if [ -e "${rootfs_file}" ]; then
            tar xjf "${rootfs_file}" -C "${CHROOT_DIR}"
        elif [ -z "${rootfs_file##http*}" ]; then
            fetch "${rootfs_file}" | tar xj -C "${CHROOT_DIR}"
        else
            msg "fail"; return 1
        fi
        is_ok "fail" "done" || return 1
    ;;
    *)
        msg "Incorrect file type: tar, tar.gz, tar.bz2 or tar.xz archives supported."
        return 1
    ;;
    esac
    return 0
}

# Android puts everything an app starts in the app's control group, and
# stops the whole group when it stops the app. Where "su" does not start
# its commands from a process of its own (KernelSU), that takes in the
# container: its services would end with the app. Android also sorts
# processes by what is on the screen, and a command begins in the app's
# place: started while the app was not in front, the whole container would
# stay in the "background" group, with half of the processor's cores at
# most. So a command run as root leaves all these groups for the top ones.
leave_app_cgroup()
{
    [ "$(id -u 2>/dev/null)" = "0" ] || return 0
    local dir
    for dir in $(awk '
        FNR == 1 { file++ }
        file == 1 {
            names = $0; sub(/^[0-9]*:/, "", names)
            group = names; sub(/^[^:]*:/, "", group); sub(/:.*/, "", names)
            if (group == "/") next
            app = group ~ /^\/uid_[0-9]+\/pid_[0-9]+$/
            if (names == "") { if (app) leave["cgroup2"] = 1; next }
            count = split(names, name, ",")
            for (i = 1; i <= count; i++)
                if (app || name[i] ~ /^(cpuset|schedtune|cpu|blkio|freezer)$/) leave[name[i]] = 1
            next
        }
        $3 == "cgroup2" && ("cgroup2" in leave) { print $2 }
        $3 == "cgroup" {
            count = split($4, name, ",")
            for (i = 1; i <= count; i++) if (name[i] in leave) { print $2; break }
        }' /proc/$$/cgroup /proc/mounts 2>/dev/null)
    do
        { echo $$ > "${dir}/cgroup.procs"; } 2>/dev/null
    done
    return 0
}

rootfs_export()
{
    local rootfs_file="$1"
    [ -n "${rootfs_file}" ] || return 1

    local kind
    case "${rootfs_file}" in
    *gz) kind="gz" ;;
    *bz2) kind="bz2" ;;
    *xz) kind="xz" ;;
    *)
        msg "Incorrect filename, supported only gz, bz2 or xz archives."
        return 1
    ;;
    esac

    # The folder is made if it is not there (Documents, the app's default,
    # is not on every device).
    mkdir -p "$(dirname "${rootfs_file}")" 2>/dev/null

    container_mounted || container_mount root || return 1

    # The env's own xz can only unpack, so an xz archive is packed by the
    # container's xz.
    if [ "${kind}" = "xz" ] && [ ! -x "${CHROOT_DIR}/usr/bin/xz" ]; then
        msg "The container has no xz (package xz-utils); export as tar.gz instead."
        return 1
    fi

    # /dev, /sys and /proc are the device's. What is in /run belongs to the
    # running system and is made anew at every start; a desktop session can
    # leave a mount there that not even root may read, which fails the archive.
    # /system, /system_ext, /vendor, /apex and /linkerconfig are Android's,
    # which core/gpu shows in the container for the device's own driver: only
    # the folders go in. The patterns are for tar, so the shell does not expand them.
    local excludes="--exclude=./dev --exclude=./sys --exclude=./proc --exclude=./run/*"
    excludes="${excludes} --exclude=./system/* --exclude=./system_ext/* --exclude=./vendor/* --exclude=./apex/* --exclude=./linkerconfig/*"
    set -f
    local errors="${TEMP_DIR}/export.err"
    local status="${TEMP_DIR}/export.status"
    local result=0
    rm -f "${errors}" "${status}"

    msg -n "Exporting rootfs as tar.${kind} archive ... "
    case "${kind}" in
    gz)
        tar czf "${rootfs_file}" ${excludes} -C "${CHROOT_DIR}" . 2>"${errors}"
        result=$?
    ;;
    bz2)
        tar cjf "${rootfs_file}" ${excludes} -C "${CHROOT_DIR}" . 2>"${errors}"
        result=$?
    ;;
    xz)
        (
            tar cf - ${excludes} -C "${CHROOT_DIR}" . 2>"${errors}"
            echo $? > "${status}"
        ) | { set +f; chroot_exec /usr/bin/xz -T0 --memlimit-compress=30% -c; } > "${rootfs_file}" 2>>"${errors}"
        result=$?
        [ "$(cat "${status}" 2>/dev/null)" = "0" ] || result=1
    ;;
    esac
    set +f

    # Error output is hidden unless Debug Mode is on, so say here why an
    # export failed.
    if [ "${result}" -eq 0 ]; then
        msg "done"
    else
        msg "fail"
        [ ! -s "${errors}" ] || cat "${errors}"
        [ -s "${rootfs_file}" ] || rm -f "${rootfs_file}"
    fi
    rm -f "${errors}" "${status}"
    return ${result}
}

container_status()
{
    local model=$(which getprop >/dev/null && getprop ro.product.model)
    if [ -n "${model}" ]; then
        msg -n "Device: "
        msg "${model}"
    fi

    local android=$(which getprop >/dev/null && getprop ro.build.version.release)
    if [ -n "${android}" ]; then
        msg -n "Android: "
        msg "${android}"
    fi

    msg -n "Architecture: "
    msg "$(uname -m)"

    msg -n "Kernel: "
    msg "$(uname -r)"

    msg -n "Memory: "
    local mem_total=$(grep ^MemTotal /proc/meminfo | awk '{print $2}')
    let mem_total=${mem_total}/1024
    local mem_free=$(grep ^MemFree /proc/meminfo | awk '{print $2}')
    let mem_free=${mem_free}/1024
    msg "${mem_free}/${mem_total} MB"

    msg -n "Swap: "
    local swap_total=$(grep ^SwapTotal /proc/meminfo | awk '{print $2}')
    let swap_total=${swap_total}/1024
    local swap_free=$(grep ^SwapFree /proc/meminfo | awk '{print $2}')
    let swap_free=${swap_free}/1024
    msg "${swap_free}/${swap_total} MB"

    msg -n "SELinux: "
    selinux_inactive && msg "inactive" || msg "active"

    msg -n "Loop devices: "
    loop_support && msg "yes" || msg "no"

    msg -n "Support binfmt_misc: "
    multiarch_support && msg "yes" || msg "no"

    msg -n "Supported FS: "
    local supported_fs=$(printf '%s ' $(grep -v nodev /proc/filesystems | sort))
    msg "${supported_fs}"

    msg -n "Installed system: "
    local linux_version=$([ -r "${CHROOT_DIR}/etc/os-release" ] && . "${CHROOT_DIR}/etc/os-release"; [ -n "${PRETTY_NAME}" ] && echo "${PRETTY_NAME}" || echo "unknown")
    msg "${linux_version}"

    msg "Status of components: "
    local DO_ACTION='do_status'
    component_exec "${INCLUDE}"

    local item
    # Battery protection (bin/trixie-battery, which the app starts), set off
    # by an empty line before and after
    if [ -f "${ENV_DIR}/bin/trixie-battery" ]; then
        msg ""
        msg "Battery protection: "
        "${ENV_DIR}/bin/busybox" sh "${ENV_DIR}/bin/trixie-battery" --status 2>&1 |
        while IFS= read -r item
        do
            msg "* ${item}"
        done
        msg ""
    fi

    msg "Mounted parts: "
    for item in $(grep "${CHROOT_DIR%/}" /proc/mounts | awk '{print $2}' | sed "s|${CHROOT_DIR%/}/*|/|g")
    do
        msg "* ${item}"
    done
}

helper()
{
cat <<EOF
Trixie.apk ${VERSION}
(c) 2012-2019 Anton Skshidlevsky, GPLv3

USAGE:
   ${0##*/} [OPTIONS] COMMAND ...

OPTIONS:
   -p NAME - configuration profile
   -d - enable debug mode
   -t - enable trace mode

COMMANDS:
   config [...] [PARAMETERS] [NAME ...] - configuration management
      - without parameters displays a list of configurations
      -r - remove the current configuration
      -i FILE - import the configuration
      -x - dump of the current configuration
      -l - list of dependencies for the specified or are connected components
      -a - list of all components without check compatibility
   deploy [...] [PARAMETERS] [-n NAME] [NAME ...] - install the distribution and included components
      -m - mount the container before deployment
      -i - install without configure
      -c - configure without install
      -n NAME - skip installation of this component
   import FILE|URL - import a rootfs into the current container from archive (tgz, tbz2 or txz)
   export FILE - export the current container as a rootfs archive (tgz, tbz2 or txz)
   shell [-u USER] [COMMAND] - execute the specified command in the container, by default /bin/bash
      -u USER - switch to the specified user
   mount - mount the container
   umount - unmount the container
   start [-m] [-k] [-d open|warm|none] [NAME ...] - start all included or only specified components; a container that runs is stopped first
      -m - mount the container before start
      -k - leave a container that already runs as it is
      -d - what the start does with the desktop: open it, start its session only, or neither
   stop [-u] [NAME ...] - stop all included or only specified components
      -u - unmount the container after stop
   status [NAME ...] - display the status of the container and components
   help [NAME ...] - show this help or help of components

EOF
}

do_info()
{
cat <<EOF
Name: ${COMPONENT}
Description: ${DESC}
Target: ${TARGET}
Depends: ${DEPENDS}
Help:

EOF
}

# The container's mounts are in the mount namespace of the root shell that
# started it, which is the app process's. When Android starts the app process
# again (after an update, or after it was killed), its root shells get a new
# namespace: they do not see the mounts, "stop" says the container is not
# mounted while it runs, and "start" would mount and start it a second time.
# So when the container is not mounted here but is in another namespace, run
# the command there. The namespace is found by its processes: one inside the
# container (its root is the container: initd, a service), whose own mount
# list hides the container's mount point, or one outside it that lists the
# mount. The container's own mount point is copied to other namespaces, what
# is mounted in it is not (mount_part), so its /proc says where it is mounted.
# BusyBox's nsenter enters it, as Android's own fails on some devices
# ("/proc/PID/ns/ipc"). On a kernel that cannot change the namespace, the
# command runs here as before.
join_container_namespace()
{
    [ "$(id -u 2>/dev/null)" = "0" ] || return 0
    [ -z "${TRIXIE_NS_JOINED}" ] || return 0
    [ "${METHOD}" = "chroot" ] || return 0
    [ -n "${CHROOT_DIR}" ] || return 0
    is_mounted "${CHROOT_DIR}" && is_mounted "${CHROOT_DIR%/}/proc" && return 0
    local nsenter="${ENV_DIR}/bin/busybox nsenter"
    # One process of each namespace is enough, and one program reads the
    # links or the lists of all: a program or two for each of Android's
    # processes took eight seconds of a start on a phone that runs 500.
    local pid inside spaces
    inside=$(ls -l /proc/[0-9]*/root 2>/dev/null |
        sed -n "s|^.* /proc/\([0-9]*\)/root -> ${CHROOT_DIR%/}\$|\1|p")
    spaces=$(ls -l /proc/[0-9]*/ns/mnt 2>/dev/null | awk '!seen[$NF]++ { print $(NF - 2) }' |
        sed -n 's|^/proc/\([0-9]*\)/ns/mnt$|/proc/\1/mounts|p')
    [ -n "${spaces}" ] || spaces=$(ls -d /proc/[0-9]*/mounts 2>/dev/null)
    for pid in ${inside} $(grep -l " ${CHROOT_DIR%/}/proc " ${spaces} /dev/null 2>/dev/null | sed 's|^/proc/\([0-9]*\)/.*|\1|')
    do
        ${nsenter} -t "${pid}" -m grep -q " ${CHROOT_DIR%/}/proc " /proc/mounts 2>/dev/null || continue
        TRIXIE_NS_JOINED=1 ${nsenter} -t "${pid}" -m sh "${ENV_DIR}/bin/trixie" "$@"
        exit $?
    done
    return 0
}

################################################################################

umask 0022
unset LANG
if [ -z "${ENV_DIR}" ]; then
    ENV_DIR=$(readlink "$0")
    ENV_DIR="${ENV_DIR%/*}"
    if [ -z "${ENV_DIR}" ]; then
        ENV_DIR=$(realpath "${0%/*}")
    fi
fi
if [ -e "${ENV_DIR}/cli.conf" ]; then
    . "${ENV_DIR}/cli.conf"
fi
if [ -z "${CONFIG_DIR}" ]; then
    CONFIG_DIR="${ENV_DIR}/config"
fi
if [ -z "${INCLUDE_DIR}" ]; then
    INCLUDE_DIR="${ENV_DIR}/include"
fi
leave_app_cgroup

if [ -z "${TEMP_DIR}" ]; then
    TEMP_DIR="${ENV_DIR}/tmp"
fi
if [ -z "${CHROOT_DIR}" ]; then
    CHROOT_DIR="${ENV_DIR}/mnt"
fi
if [ -z "${METHOD}" ]; then
    METHOD="chroot"
fi
join_container_namespace "$@"

# parse options
OPTIND=1
while getopts :p:dt FLAG
do
    case "${FLAG}" in
    p)
        PROFILE="${OPTARG}"
    ;;
    d)
        DEBUG_MODE="true"
    ;;
    t)
        TRACE_MODE="true"
    ;;
    *)
        if [ ${OPTIND} -gt 1 ]; then
            let OPTIND=OPTIND-1
        fi
        break
    ;;
    esac
done
shift $((OPTIND-1))

# log level
exec 3>&1
if [ "${DEBUG_MODE}" != "true" -a "${TRACE_MODE}" != "true" ]; then
    exec 2>/dev/null
fi
if [ "${TRACE_MODE}" = "true" ]; then
    set -x
fi

# which config
CONF_FILE=$(config_which "${PROFILE}")
PROFILE=$(basename "${CONF_FILE}" ".conf")

# read config
OPTLST=" " # space is required
params_read "${CONF_FILE}"

# A relative installation path (the default is "trixie") is a folder of the
# app's own, wherever the command is run from. Without this it was looked for
# in the current folder, so "trixie mount" worked only from the app's folder.
case "${TARGET_PATH}" in
""|/*) ;;
*) TARGET_PATH="${ENV_DIR}/${TARGET_PATH}" ;;
esac

# fix params
WITHOUT_CHECK="false"
WITHOUT_DEPENDS="false"
REVERSE_DEPENDS="false"
EXCLUDE_COMPONENTS=""

# make dirs
[ -d "${CONFIG_DIR}" ] || mkdir "${CONFIG_DIR}"
[ -d "${INCLUDE_DIR}" ] || mkdir "${INCLUDE_DIR}"
[ -d "${TEMP_DIR}" ] || mkdir "${TEMP_DIR}"
[ -d "${CHROOT_DIR}" ] || mkdir "${CHROOT_DIR}"

# parse command
OPTCMD="$1"; shift
case "${OPTCMD}" in
config|conf)
    if [ $# -eq 0 ]; then
        config_list "${CONF_FILE}"
        exit $?
    fi
    conf_file="${CONF_FILE}"

    # parse options
    OPTIND=1
    while getopts :i:rxla FLAG
    do
        case "${FLAG}" in
        r)
            config_remove "${CONF_FILE}"
            exit $?
        ;;
        x)
            dump_flag="true"
        ;;
        i)
            conf_file=$(config_which "${OPTARG}")
        ;;
        l)
            list_flag="true"
        ;;
        a)
            WITHOUT_CHECK="true"
        ;;
        *)
            if [ ${OPTIND} -gt 1 ]; then
                let OPTIND=OPTIND-1
            fi
            break
        ;;
        esac
    done
    shift $((OPTIND-1))

    if [ "${dump_flag}" = "true" ]; then
        [ -e "${CONF_FILE}" ] && cat "${CONF_FILE}"
    elif [ "${list_flag}" = "true" ]; then
        if [ $# -eq 0 ]; then
            if [ "${WITHOUT_CHECK}" = "true" ]; then
                component_list
            else
                component_list "${INCLUDE}"
            fi
        else
            component_list "$@"
        fi
    else
        config_update "${conf_file}" "${CONF_FILE}" "$@"
    fi
;;
deploy)
    DO_ACTION='do_install && do_configure'

    # parse options
    OPTIND=1
    while getopts :n:mic FLAG
    do
        case "${FLAG}" in
        m)
            mount_flag="true"
        ;;
        i)
            DO_ACTION='do_install'
        ;;
        c)
            DO_ACTION='do_configure'
        ;;
        n)
            EXCLUDE_COMPONENTS="${EXCLUDE_COMPONENTS} ${OPTARG}"
        ;;
        *)
            if [ ${OPTIND} -gt 1 ]; then
                let OPTIND=OPTIND-1
            fi
            break
        ;;
        esac
    done
    shift $((OPTIND-1))

    # parse parameters
    params_parse "$@"
    shift $((OPTIND-1))

    container_lock install || exit 1

    # without the part that unpacks the image (Configure), it needs a whole one
    case "${DO_ACTION} ${EXCLUDE_COMPONENTS} " in
    "do_configure "*|*" bootstrap "*)
        if install_unfinished; then
            msg "The last install did not finish: choose Install again."
            exit 1
        fi
    ;;
    esac

    if [ "${mount_flag}" = "true" ]; then
        container_mount || exit 1
    fi

    if [ $# -gt 0 ]; then
        component_exec "$@"
    else
        component_exec "${INCLUDE}"
    fi
    deploy_status=$?
    [ ${deploy_status} -ne 0 ] || install_end
    container_unlock
    exit ${deploy_status}
;;
import)
    rootfs_import "$@"
;;
export)
    rootfs_export "$@"
;;
shell)
    container_shell "$@"
;;
mount)
    container_mount
;;
umount)
    container_umount
;;
start)
    # parse options: -m mounts the container first; -d says what the start
    # does with the desktop: "open" (the default) opens it, "warm" starts its
    # session with no client, "none" leaves it (the app's starts, while
    # Automatic start in its settings is Server); -k leaves a container that already runs as
    # it is (the boot's start, which may come after Home has started it)
    OPTIND=1
    DESKTOP="open"
    while getopts :mkd: FLAG
    do
        case "${FLAG}" in
        m)
            mount_flag="true"
        ;;
        k)
            keep_flag="true"
        ;;
        d)
            DESKTOP="${OPTARG}"
        ;;
        *)
            if [ ${OPTIND} -gt 1 ]; then
                let OPTIND=OPTIND-1
            fi
            break
        ;;
        esac
    done
    shift $((OPTIND-1))

    # Never into an install that is under way or was cut short, whatever asks
    # for the start: Android's boot, Home, a button, or (with a component)
    # its power and network events.
    if [ $# -eq 0 ]; then
        if ! container_lock start; then
            # the boot's start finds another one under way: nothing is wrong
            [ "${keep_flag}" = "true" ] && exit 0
            exit 1
        fi
        if install_unfinished; then
            msg "The last install did not finish: choose Install again."
            exit 1
        fi
    elif install_unfinished; then
        exit 0
    fi

    # Before any service opens a connection, and also when the container runs
    # already: Android's own restart without the phone's (the boot's start
    # comes again then) turns the protection on again.
    if [ $# -eq 0 ]; then
        local_network_allow
    fi

    # The console's first lines, as a stop's are; not when a container that
    # runs is left as it is
    if [ $# -eq 0 ] && ! { [ "${keep_flag}" = "true" ] && container_running; }; then
        msg "—————————————————————————————————————————————"
        msg "    *** Container startup in progress ***"
        msg "—————————————————————————————————————————————"
        msg " "
    fi

    # A start of the container while it runs stops it first, as "stop -u"
    # does. A second start on top of the first ended the first one's init
    # but left its services running, and started every one of them again
    # beside them: services failed, and the desktop did not come up. (Not a
    # start of single components, as Android's power and network events
    # ask for.)
    if [ $# -eq 0 ] && container_running; then
        if [ "${keep_flag}" = "true" ]; then
            msg "The container is running."
            exit 0
        fi
        msg "The container is running: it is stopped first."
        container_stop
        msg " "
        container_umount
        msg " "
    fi

    if [ "${mount_flag}" = "true" ]; then
        container_mount || exit 1
    fi

    export DESKTOP
    if [ $# -gt 0 ]; then
        container_start "$@"
        exit $?
    fi
    container_start 9>&-
    start_status=$?
    container_unlock
    exit ${start_status}
;;
stop)
    # parse options
    OPTIND=1
    while getopts :u FLAG
    do
        case "${FLAG}" in
        u)
            umount_flag="true"
        ;;
        *)
            if [ ${OPTIND} -gt 1 ]; then
                let OPTIND=OPTIND-1
            fi
            break
        ;;
        esac
    done
    shift $((OPTIND-1))

    container_stop "$@" || exit 1

    if [ "${umount_flag}" = "true" ]; then
        # A blank line between the services' lines and the unmount's: a
        # space, as the app does not show an empty line.
        msg " "
        container_umount
    fi
;;
status)
    if [ $# -gt 0 ]; then
        DO_ACTION='do_status'
        component_exec "$@"
    else
        container_status
    fi
;;
help)
    if [ $# -eq 0 ]; then
        helper
        if [ -n "${INCLUDE}" ]; then
            msg "PARAMETERS: "
            WITHOUT_CHECK="true"
            REVERSE_DEPENDS="true"
            DO_ACTION='do_help'
            component_exec "${INCLUDE}" ||
            msg -e '   Included components do not have parameters.\n'
        fi
    else
        WITHOUT_CHECK="true"
        WITHOUT_DEPENDS="true"
        DO_ACTION='do_info && do_help'
        component_exec "$@"
    fi
;;
*)
    helper
;;
esac
