#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
# OpenGL in the container through the device's own GPU. A virgl renderer runs
# on the Android side (contrib/virglrenderer/build.sh builds it) and draws what
# Mesa's "virpipe" driver in the container sends it over a socket.
#
# Not every device can do this: the renderer needs a GPU driver with OpenGL
# ES 3. So nothing in the container is told to use it until a
# test program has drawn through it. The test leaves the file /run/virgl/ok,
# and the desktop session uses virgl only when that file is there. Without
# it, everything stays on software rendering, as before.

VIRGL_SERVER="${ENV_DIR}/bin/virgl_test_server_android"
VIRGL_RUN="/run/virgl"
VIRGL_SOCKET="${VIRGL_RUN}/vtest.sock"
VIRGL_PIDFILE="${TEMP_DIR}/virgl-keep.pid"

virgl_stop()
{
    # The loop that restarts the renderer first, then the renderer.
    if [ -e "${VIRGL_PIDFILE}" ]; then
        kill "$(cat "${VIRGL_PIDFILE}")" 2>/dev/null
        rm -f "${VIRGL_PIDFILE}"
    fi
    pkill -f "virgl_test_server_android --socket-path ${CHROOT_DIR}${VIRGL_SOCKET}" 2>/dev/null
    rm -rf "${CHROOT_DIR}${VIRGL_RUN}"
    return 0
}

# Runs the renderer and starts it again if it ends, as a program that has
# lost it cannot draw at all. Three ends within ten seconds of starting mean
# it cannot run here: give up and take the mark away, so the next session
# renders in software.
virgl_keep()
{
    local failures=0 started
    while [ ${failures} -lt 3 ]
    do
        started=$(date +%s)
        # umask 0: the socket is for every user in the container.
        (umask 0; LD_LIBRARY_PATH="${ENV_DIR}/bin" exec "${VIRGL_SERVER}" \
            --socket-path "${CHROOT_DIR}${VIRGL_SOCKET}") >/dev/null 2>&1
        if [ $(( $(date +%s) - started )) -lt 10 ]; then
            failures=$((failures + 1))
        else
            failures=0
        fi
        [ -d "${CHROOT_DIR}${VIRGL_RUN}" ] || return 0
        sleep 1
    done
    rm -f "${CHROOT_DIR}${VIRGL_RUN}/ok"
}

# Draws once through the renderer, without a window, and marks success.
virgl_test()
{
    local tries=0 out
    while [ ! -S "${CHROOT_DIR}${VIRGL_SOCKET}" ] && [ ${tries} -lt 25 ]
    do
        sleep 0.2
        tries=$((tries + 1))
    done
    [ -S "${CHROOT_DIR}${VIRGL_SOCKET}" ] || return 1
    out=$(chroot_exec -u root "env -u DISPLAY LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=virpipe VTEST_SOCKET_NAME=${VIRGL_SOCKET} timeout 10 eglinfo -B -p surfaceless" 2>/dev/null)
    case "${out}" in
    *"renderer: virgl"*)
        : > "${CHROOT_DIR}${VIRGL_RUN}/ok"
        chmod 644 "${CHROOT_DIR}${VIRGL_RUN}/ok"
    ;;
    esac
    return 0
}

do_start()
{
    virgl_stop
    [ -x "${VIRGL_SERVER}" ] || return 0
    # "touch /etc/novirgl" in the container keeps it on software rendering.
    [ ! -e "${CHROOT_DIR}/etc/novirgl" ] || return 0

    mkdir -p "${CHROOT_DIR}${VIRGL_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${VIRGL_RUN}"
    # Both run beside the rest of the start, and must not keep the output
    # of the start open, or whatever reads that output through a pipe (the
    # app, "cli.sh shell CMD | ...", adb) waits for as long as the renderer
    # runs: cli.sh's copy of it on descriptor 3 included. The redirections are
    # made with exec inside the subshell: on "( ... ) >/dev/null &" BusyBox's
    # shell keeps copies of the old descriptors (10 and up) until the
    # subshell ends, which the renderer's never does.
    ( exec >/dev/null 2>&1 3>&- </dev/null; virgl_keep ) &
    echo $! > "${VIRGL_PIDFILE}"
    ( exec >/dev/null 2>&1 3>&- </dev/null; virgl_test ) &
    return 0
}

do_stop()
{
    virgl_stop
}

do_status()
{
    msg -n ":: ${COMPONENT} ... "
    [ -e "${CHROOT_DIR}${VIRGL_RUN}/ok" ]
    is_ok "software rendering" "in use"
    return 0
}

do_help()
{
cat <<EOF
   OpenGL through the device's GPU (virgl) is used when the device can do
   it. Create /etc/novirgl in the container to keep software rendering.

EOF
}
