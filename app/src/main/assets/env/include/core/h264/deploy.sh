#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
# H.264 for computers that connect, from the device's own encoder
# (contrib/h264). trixie-h264 runs on the Android side and encodes for
# xrdp, which loads libtrixie-h264.so (trixie-xrdp) and sends it the frames.
#
# The encoder is found and tested here: trixie-h264 test encodes a short
# picture with each hardware H.264 encoder Android lists and names the
# fastest that does it well. Only then is /run/trixie-h264/ok there, which
# xrdp's library looks for; without it xrdp encodes with x264, as before.
# The test runs once for each Android and app: what it found is kept. A test
# that never ended (the device went down with it) counts as a failure, so it
# is not run again on that Android.

H264_HELPER="${ENV_DIR}/bin/trixie-h264"
H264_RUN="/run/trixie-h264"
H264_SOCKET="${H264_RUN}/h264.sock"
H264_PIDFILE="${TEMP_DIR}/h264-keep.pid"
# What the last test found: "for" (the Android and the helper it was for),
# "encoder" (its name, empty for none) and "testing" while it runs.
H264_KEPT="${ENV_DIR}/h264-kept"

h264_stop()
{
    if [ -e "${H264_PIDFILE}" ]; then
        kill "$(cat "${H264_PIDFILE}")" 2>/dev/null
        rm -f "${H264_PIDFILE}"
    fi
    pkill -f "trixie-h264 serve ${CHROOT_DIR}${H264_SOCKET}" 2>/dev/null
    rm -rf "${CHROOT_DIR}${H264_RUN}"
    return 0
}

h264_for()
{
    getprop ro.build.fingerprint
    ls -lL "${H264_HELPER}"
}

# The encoder to use, from the last test where it is for this Android and
# helper, or from a new test.
h264_encoder()
{
    local for
    for=$(h264_for)
    if [ "$(cat "${H264_KEPT}/for" 2>/dev/null)" = "${for}" ]; then
        [ -e "${H264_KEPT}/testing" ] && return 0
        cat "${H264_KEPT}/encoder" 2>/dev/null
        return 0
    fi
    rm -rf "${H264_KEPT}" && mkdir -p "${H264_KEPT}" || return 0
    echo "${for}" > "${H264_KEPT}/for"
    : > "${H264_KEPT}/testing"
    sync
    timeout 60 "${H264_HELPER}" test > "${H264_KEPT}/encoder" 2> "${H264_KEPT}/log" </dev/null ||
        : > "${H264_KEPT}/encoder"
    rm -f "${H264_KEPT}/testing"
    cat "${H264_KEPT}/encoder"
}

# Runs the helper and starts it again if it ends. Three ends within ten
# seconds of starting mean it cannot run here: the mark goes, and xrdp's
# next encoder is x264.
h264_keep()
{
    local failures=0 started
    while [ ${failures} -lt 3 ]
    do
        started=$(date +%s)
        "${H264_HELPER}" serve "${CHROOT_DIR}${H264_SOCKET}" "$1" >/dev/null 2>&1 </dev/null
        if [ $(( $(date +%s) - started )) -lt 10 ]; then
            failures=$((failures + 1))
        else
            failures=0
        fi
        [ -d "${CHROOT_DIR}${H264_RUN}" ] || return 0
        sleep 1
    done
    rm -f "${CHROOT_DIR}${H264_RUN}/ok"
}

do_start()
{
    local name tries=0
    h264_stop
    [ -x "${H264_HELPER}" ] || return 0
    # "touch /etc/noh264" in the container keeps x264.
    [ ! -e "${CHROOT_DIR}/etc/noh264" ] || return 0
    name=$(h264_encoder)
    [ -n "${name}" ] || return 0
    mkdir -p "${CHROOT_DIR}${H264_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${H264_RUN}"
    # As core/virgl's renderer: beside the start, without its output.
    ( exec >/dev/null 2>&1 3>&- </dev/null; h264_keep "${name}" ) &
    echo $! > "${H264_PIDFILE}"
    # The mark once the helper takes connections, also beside the start:
    # xrdp looks for it only when a computer connects.
    (
        exec >/dev/null 2>&1 3>&- </dev/null
        while [ ! -S "${CHROOT_DIR}${H264_SOCKET}" ] && [ ${tries} -lt 25 ]
        do
            sleep 0.2
            tries=$((tries + 1))
        done
        [ -S "${CHROOT_DIR}${H264_SOCKET}" ] || exit 0
        echo "${name}" > "${CHROOT_DIR}${H264_RUN}/ok"
        chmod 644 "${CHROOT_DIR}${H264_RUN}/ok"
    ) &
    return 0
}

do_stop()
{
    h264_stop
}

do_status()
{
    msg -n ":: ${COMPONENT} ... "
    [ -e "${CHROOT_DIR}${H264_RUN}/ok" ]
    is_ok "x264" "$(cat "${CHROOT_DIR}${H264_RUN}/ok" 2>/dev/null)"
    return 0
}

do_help()
{
cat <<EOF
   Computers that connect get H.264 from the device's own encoder, where
   it has one that works, and from x264 otherwise. /etc/noh264 in the
   container keeps x264.

EOF
}
