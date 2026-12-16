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
#
# The same renderer gives the container Vulkan, through Venus: Mesa's
# virtio Vulkan driver in the container (trixie-turnip-build builds it)
# sends Vulkan over the socket, and virgl_render_server_android runs it on
# the phone's own Vulkan driver (Android 8 and newer). Its own test leaves
# /run/virgl/vulkan, the variables the session needs for it.

VIRGL_SERVER="${ENV_DIR}/bin/virgl_test_server_android"
VIRGL_RENDER_SERVER="${ENV_DIR}/bin/virgl_render_server_android"
VIRGL_RUN="/run/virgl"
VIRGL_SOCKET="${VIRGL_RUN}/vtest.sock"
VIRGL_PIDFILE="${TEMP_DIR}/virgl-keep.pid"
# What the test found at the last start: the files it left in /run/virgl, and
# the Android, the drivers and the setting they are for ("for").
VIRGL_KEPT="${ENV_DIR}/virgl-kept"

virgl_stop()
{
    # The loop that restarts the renderer first, then the renderer.
    if [ -e "${VIRGL_PIDFILE}" ]; then
        kill "$(cat "${VIRGL_PIDFILE}")" 2>/dev/null
        rm -f "${VIRGL_PIDFILE}"
    fi
    pkill -f "virgl_test_server_android .*--socket-path ${CHROOT_DIR}${VIRGL_SOCKET}" 2>/dev/null
    pkill -f "${VIRGL_RENDER_SERVER}" 2>/dev/null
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
        # --venus: Vulkan too, in the render server, which loads the
        # phone's Vulkan only when a client asks for it.
        (umask 0; LD_LIBRARY_PATH="${ENV_DIR}/bin" \
            RENDER_SERVER_EXEC_PATH="${VIRGL_RENDER_SERVER}" exec "${VIRGL_SERVER}" \
            --venus --socket-path "${CHROOT_DIR}${VIRGL_SOCKET}") >/dev/null 2>&1
        if [ $(( $(date +%s) - started )) -lt 10 ]; then
            failures=$((failures + 1))
        else
            failures=0
        fi
        [ -d "${CHROOT_DIR}${VIRGL_RUN}" ] || return 0
        sleep 1
    done
    rm -f "${CHROOT_DIR}${VIRGL_RUN}/ok" "${CHROOT_DIR}${VIRGL_RUN}/vulkan"
}

# Draws once through the renderer, without a window, and marks success.
#
# Mesa offers OpenGL ES 3 only where the packed float format (R11G11B10) can
# be drawn into, as OpenGL 3 asks; OpenGL ES 3 asks it only of a texture,
# and many GLES 3 drivers (older Malis, which have no float colour buffer)
# can sample it and not draw into it. Where Mesa would stay at OpenGL ES 2
# for that alone, the test leaves MESA_EXTENSION_OVERRIDE=+GL_EXT_packed_float
# in /run/virgl/env for the session: Mesa then works out OpenGL ES 3 itself,
# from all else it needs, and a framebuffer of that format is still
# incomplete, as OpenGL ES 3 has it without EXT_color_buffer_float.
virgl_test()
{
    local tries=0 out run
    while [ ! -S "${CHROOT_DIR}${VIRGL_SOCKET}" ] && [ ${tries} -lt 25 ]
    do
        sleep 0.2
        tries=$((tries + 1))
    done
    [ -S "${CHROOT_DIR}${VIRGL_SOCKET}" ] || return 1
    run="env -u DISPLAY LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=virpipe VTEST_SOCKET_NAME=${VIRGL_SOCKET} timeout 10 eglinfo -B -p surfaceless"
    out=$(chroot_exec -u root "${run}" 2>/dev/null)
    case "${out}" in
    *"renderer: virgl"*)
        case "${out}" in
        *"profile version: OpenGL ES 2."*)
            case "$(chroot_exec -u root "MESA_EXTENSION_OVERRIDE=+GL_EXT_packed_float ${run}" 2>/dev/null)" in
            *"profile version: OpenGL ES 3"*)
                echo "MESA_EXTENSION_OVERRIDE=+GL_EXT_packed_float" > "${CHROOT_DIR}${VIRGL_RUN}/env"
                chmod 644 "${CHROOT_DIR}${VIRGL_RUN}/env"
            ;;
            esac
        ;;
        esac
        : > "${CHROOT_DIR}${VIRGL_RUN}/ok"
        chmod 644 "${CHROOT_DIR}${VIRGL_RUN}/ok"
    ;;
    esac
    vulkan_test
    return 0
}

# Lists the Vulkan devices once through the renderer, keeps the list (or
# why there is none) in /run/virgl/vulkaninfo, and marks success where
# Venus's device is one of them: Mesa's virtio driver uses the socket only
# with VN_DEBUG=vtest. Vulkan windows draw into images of their own, which
# the driver puts on the screen through X (MESA_VK_WSI_DEBUG=sw), as the
# desktop's X server has no DRI3 to take them from the GPU. Without Vulkan
# on the Android side (Android 5.1) vulkaninfo ends at once, with no device.
# Venus's device is known by its name: where Android's driver has only
# Vulkan 1.1 (an Adreno 630's on Android 13) the summary gives no driver ID.
vulkan_test()
{
    local env="VN_DEBUG=vtest MESA_VK_WSI_DEBUG=sw" info="${CHROOT_DIR}${VIRGL_RUN}/vulkaninfo"
    [ -x "${VIRGL_RENDER_SERVER}" ] || return 0
    chroot_exec -u root "command -v vulkaninfo >/dev/null && env -u DISPLAY ${env} VTEST_SOCKET_NAME=${VIRGL_SOCKET} timeout 20 vulkaninfo --summary" > "${info}" 2>&1
    chmod 644 "${info}"
    case "$(cat "${info}")" in
    *"Virtio-GPU Venus"*)
        echo "${env}" | tr ' ' '\n' > "${CHROOT_DIR}${VIRGL_RUN}/vulkan"
        chmod 644 "${CHROOT_DIR}${VIRGL_RUN}/vulkan"
    ;;
    esac
}

# The test, its result for the app's setting, and both kept for the next start.
virgl_test_keep()
{
    local kept="${VIRGL_KEPT}.new" file
    rm -rf "${kept}" && mkdir -p "${kept}"
    virgl_test >/dev/null 2>&1 </dev/null
    # a stop has begun, or the renderer gave up: nothing was found out
    [ -d "${CHROOT_DIR}${VIRGL_RUN}" ] || { rm -rf "${kept}"; return 0; }
    for file in ok env vulkan vulkaninfo
    do
        [ ! -e "${CHROOT_DIR}${VIRGL_RUN}/${file}" ] || cp "${CHROOT_DIR}${VIRGL_RUN}/${file}" "${kept}/"
    done
    virgl_for "${kept}" > "${kept}/for"
    rm -rf "${VIRGL_KEPT}" && mv "${kept}" "${VIRGL_KEPT}"
    if [ -e "${VIRGL_KEPT}/ok" ]; then
        : > "${ENV_DIR}/gpu/virgl"
        chmod 644 "${ENV_DIR}/gpu/virgl"
    else
        rm -f "${ENV_DIR}/gpu/virgl"
    fi
}

# virgl_for FOLDER: what the results in it are for. One without OpenGL or
# Vulkan is for this run of Android only: a restart may mend what was wrong.
virgl_for()
{
    [ -e "$1/ok" ] && [ -e "$1/vulkan" ] || cat /proc/sys/kernel/random/boot_id
    getprop ro.build.fingerprint
    ls -lL "${VIRGL_SERVER}" "${VIRGL_RENDER_SERVER}" "${CHROOT_DIR}/usr/bin/eglinfo" \
        "${CHROOT_DIR}"/usr/lib/*/libgallium-*.so "${CHROOT_DIR}"/usr/local/share/vulkan/icd.d/virtio_icd.*.json 2>/dev/null
}

# The result of the last start, where nothing it depends on has changed.
virgl_kept()
{
    local file
    [ "$(cat "${VIRGL_KEPT}/for" 2>/dev/null)" = "$(virgl_for "${VIRGL_KEPT}")" ] || return 1
    for file in ok env vulkan vulkaninfo
    do
        [ -e "${VIRGL_KEPT}/${file}" ] || continue
        cp "${VIRGL_KEPT}/${file}" "${CHROOT_DIR}${VIRGL_RUN}/${file}"
        chmod 644 "${CHROOT_DIR}${VIRGL_RUN}/${file}"
    done
    return 0
}

do_start()
{
    virgl_stop
    [ -x "${VIRGL_SERVER}" ] || return 0
    # "touch /etc/novirgl" in the container keeps it on software rendering.
    [ ! -e "${CHROOT_DIR}/etc/novirgl" ] || return 0
    # So does the app's GPU setting; the test still runs when core/gpu tries
    # every path, for what the setting offers.
    local test_all="${CHROOT_DIR}/run/gpu/test-all"
    [ "${GPU_DRIVER}" != software ] || [ -e "${test_all}" ] || return 0

    mkdir -p "${CHROOT_DIR}${VIRGL_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${VIRGL_RUN}"
    # The renderer runs beside the rest of the start, and must not keep
    # the output of the start open, or whatever reads that output through a
    # pipe (the app, "cli.sh shell CMD | ...", adb) waits for as long as the
    # renderer runs: cli.sh's copy of it on descriptor 3 included. The
    # redirections are made with exec inside the subshell: on
    # "( ... ) >/dev/null &" BusyBox's shell keeps copies of the old
    # descriptors (10 and up) until the subshell ends, which the renderer's
    # never does.
    ( exec >/dev/null 2>&1 3>&- </dev/null; virgl_keep ) &
    echo $! > "${VIRGL_PIDFILE}"
    # The test is part of the container's start, before the desktop's:
    # what it finds is in /run/virgl when the session starts, which only
    # reads it. OpenGL's part takes a fifth of a second, Vulkan's about one
    # (a Mali-G57).
    # It takes another second to start the programs that draw, so a start
    # that has the last one's result and draws another way (core/gpu's mode)
    # goes on with it.
    if [ -s "${CHROOT_DIR}/run/gpu/mode" ] && [ ! -e "${test_all}" ] &&
        [ "${GPU_DRIVER}" != virgl ] && virgl_kept; then
        return 0
    fi
    virgl_test_keep
    rm -f "${test_all}"
    if [ -e "${CHROOT_DIR}${VIRGL_RUN}/ok" ]; then
        # what the setting names, in place of what core/gpu found
        if [ "${GPU_DRIVER}" = virgl ]; then
            echo virgl > "${CHROOT_DIR}/run/gpu/mode"
            chmod 644 "${CHROOT_DIR}/run/gpu/mode"
        fi
    fi
    [ "${GPU_DRIVER}" != software ] || virgl_stop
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
   OpenGL through the device's GPU (virgl), and Vulkan (Venus), are used
   when the device can do them. Software as the app's GPU setting, or
   /etc/novirgl in the container, keeps software rendering.

EOF
}
