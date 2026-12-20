#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
# Graphics through the device's GPU, on the device's own terms.
#
# Every path here works offscreen (a surface, not the phone's screen), which
# is what the desktop session needs: the X server puts a picture together in
# memory, and xorgxrdp or trixie-fb sends it on. Nothing in the container
# draws on the phone's screen itself; Android's SurfaceFlinger owns that.
#
# The paths, best first, and when each is taken:
#
#   turnip     a Qualcomm phone with an Adreno 6xx or 7xx: Mesa's open
#              Vulkan driver, Turnip, draws with the GPU through the stock
#              kernel's KGSL device (/dev/kgsl-3d0), and Mesa's Zink gives
#              programs OpenGL on top of it. No blobs. Turnip is the image's
#              own build (trixie-turnip-build): Debian's leaves KGSL out.
#              Mesa's OpenGL driver for Adreno, freedreno, needs the
#              mainline msm kernel driver, which stock phones do not have.
#
#   hybris     a Mali phone, an older Adreno (5xx and before) and any phone
#              Turnip cannot draw on: libhybris lets the container's glibc
#              programs load the Android vendor driver already on the
#              device. No blob is downloaded or copied: /system, /vendor and
#              /apex are mounted in, and the wrapper loads the driver from
#              there. The image builds libhybris with trixie-hybris-build.
#
#   virgl      neither of the above, on a device whose GPU has OpenGL ES 3:
#              the core/virgl component draws what Mesa's virpipe driver in
#              the container sends over a socket. This stays a last resort;
#              it is slow.
#
#   software   everything else: llvmpipe/SwiftShader.
#
# The component writes /run/gpu/mode in the container. The desktop session
# (etc/xrdp/startwm.sh) and Chromium (etc/chromium.d/trixie-gpu) read it and
# pick the driver; where it does not name a working path they fall back to
# virgl if /run/virgl/ok is there, then to software.
#
# The app's GPU setting (GPU_DRIVER in cli.conf) names one of the four
# instead: turnip, hybris, virgl or software. It is used where its test
# passes, and the mode then names it; else the best path is, as with "auto".
# The setting offers the paths that passed, which are the files turnip,
# hybris and virgl in the app's gpu folder. Automatic stops at the first
# path that works, so the others are tried too when the folder's "for" does
# not name this Android and these drivers, which is at the first start and
# after an update of either.

GPU_RUN="/run/gpu"
GPU_MODE="${GPU_RUN}/mode"
GPU_MOUNTS="${TEMP_DIR}/gpu-mounts"
GPU_FOUND="${ENV_DIR}/gpu"

# What the vendor driver needs from Android, mounted into the container only
# for hybris: its libraries (/system, /vendor), what Android 10 and later
# keep beside them (/system_ext, where Android 15's and later's libhidlbase
# looks for hwservicemanager, and finds no gralloc without it), their
# libc and the runtime around it (/apex, whose packages are each a mount of
# their own), the linker's configuration (/linkerconfig), and Android 11's
# and later's binder devices (/dev/binderfs, a mount of its own, which the
# container's /dev has empty: Android's buffer allocator is reached through
# them, for a window's buffers). On a Turnip device nothing of Android's is
# needed, so nothing is mounted.
#
# A copy is the original's slave: an unmount in it must not reach the
# original. Where it did (Magisk's root shells have every mount shared),
# taking the copy of /apex away took Android's C library from under /apex in
# the namespace Trixie starts in, and libhybris crashed at every later start.
gpu_mount()
{
    local src dst
    : > "${GPU_MOUNTS}"
    for src in /system /system_ext /vendor /apex /linkerconfig /dev/binderfs
    do
        [ -d "${src}" ] || continue
        dst="${CHROOT_DIR}${src}"
        [ -d "${dst}" ] || mkdir -p "${dst}"
        if ! is_mounted "${dst}"; then
            if mount -o rbind "${src}" "${dst}" 2>/dev/null; then
                mount --make-rslave "${dst}" 2>/dev/null
                echo "${dst}" >> "${GPU_MOUNTS}"
            fi
        fi
    done
    return 0
}

gpu_umount()
{
    local dst
    [ -e "${GPU_MOUNTS}" ] || return 0
    while read -r dst
    do
        [ -n "${dst}" ] || continue
        if is_mounted "${dst}"; then
            umount -l "${dst}" 2>/dev/null
        fi
    done < "${GPU_MOUNTS}"
    rm -f "${GPU_MOUNTS}"
    return 0
}

# A Qualcomm phone's GPU is the stock kernel's KGSL device.
gpu_is_adreno()
{
    [ -e /dev/kgsl-3d0 ] || [ -d /sys/class/kgsl ]
}

# The container's Turnip (trixie-turnip-build) is there.
gpu_turnip_ready()
{
    ls "${CHROOT_DIR}"/usr/local/share/vulkan/icd.d/freedreno_icd.*.json >/dev/null 2>&1
}

# Zink on Turnip draws once, with no window, and says what drew it. Turnip
# drives Adreno 6xx and 7xx; on an older Adreno it finds no GPU, and Mesa
# falls back to llvmpipe, which the test does not take.
gpu_test_turnip()
{
    local out
    out=$(chroot_exec -u root "env -u DISPLAY -u LIBGL_ALWAYS_SOFTWARE GALLIUM_DRIVER=zink timeout 30 eglinfo -B -p surfaceless" 2>&1)
    gpu_log turnip "${out}"
    case "${out}" in
    *"Turnip"*)
        return 0
    ;;
    esac
    return 1
}

# The vendor's OpenGL ES driver for the container's architecture: a 64-bit
# container loads the 64-bit driver, a 32-bit one the 32-bit driver, from
# where each Android version keeps it.
gpu_has_blob()
{
    local lib=lib f
    [ -d "${CHROOT_DIR}/usr/lib/aarch64-linux-gnu" ] && lib=lib64
    # libGLES_mali.so, or libGLESv2_adreno.so and the like
    for f in /vendor/${lib}/egl/libGLES*.so /system/vendor/${lib}/egl/libGLES*.so \
        /system/${lib}/egl/libGLES*.so
    do
        [ -e "${f}" ] && return 0
    done
    return 1
}

# libui_compat_layer.so (contrib/hybris-ui), through which libhybris
# allocates a window's buffers on Android 8 and newer, where Android has
# AHardwareBuffer: the app carries it, and libhybris looks for it in the
# container's /usr/local/lib/hybris-android. An older Android has a gralloc
# module libhybris loads itself, and gets none. The library is Android's,
# of the container's word size: on a 64-bit Android the app's own is 64-bit,
# and a 32-bit container gets the 32-bit one it carries beside it.
gpu_ui_compat()
{
    local src="${ENV_DIR}/bin/libui_compat_layer.so"
    if [ ! -d "${CHROOT_DIR}/usr/lib/aarch64-linux-gnu" ] &&
        [ -e "${ENV_DIR}/bin/libui_compat_layer32.so" ]; then
        src="${ENV_DIR}/bin/libui_compat_layer32.so"
    fi
    local dir="${CHROOT_DIR}/usr/local/lib/hybris-android"
    local sdk
    sdk=$(getprop ro.build.version.sdk 2>/dev/null)
    if [ -e "${src}" ] && [ "${sdk:-0}" -ge 26 ]; then
        mkdir -p "${dir}" && chmod 755 "${dir}" || return 0
        if ! cmp -s "${src}" "${dir}/libui_compat_layer.so"; then
            cp "${src}" "${dir}/libui_compat_layer.so"
        fi
        chmod 644 "${dir}/libui_compat_layer.so"
    else
        rm -f "${dir}/libui_compat_layer.so"
    fi
    # Android's own libbinder goes with it. libhybris takes the vendor's
    # libraries first, and the vendor's libbinder does not fit Android's
    # libraries that allocate the buffers: it asks vndservicemanager for the
    # allocator, which Android 17 may come without (a program then waited for
    # ever, with its window empty), and it lacks what a newer Android's
    # libbinder_ndk needs.
    rm -f "${dir}/libbinder.so"
    if [ -e "${dir}/libui_compat_layer.so" ]; then
        local lib=lib
        [ -d "${CHROOT_DIR}/usr/lib/aarch64-linux-gnu" ] && lib=lib64
        ln -s "/system/${lib}/libbinder.so" "${dir}/libbinder.so"
    fi
    return 0
}

# libhybris is built (trixie-hybris-build).
gpu_hybris_ready()
{
    [ -e "${CHROOT_DIR}/usr/lib/hybris/libEGL.so.1" ] &&
        [ -e "${CHROOT_DIR}/usr/lib/hybris/libtrixie-tlspad.so" ]
}

# The shim libraries the ROM injects into some of its own (LineageOS and
# other ROMs built for a phone its maker no longer updates): Android's linker
# loads libshim_liblog.so with liblog.so, and the like, where the vendor's
# libraries need what the newer Android no longer has. libhybris's linker
# does the same when HYBRIS_LD_SHIM_LIBS names them, as /run/gpu/shims
# keeps them for the container: from init's LD_SHIM_LIBS, else from the
# list built into the linker of the container's architecture. Empty on a
# ROM with none, which is every maker's own.
gpu_shims()
{
    local linker=/system/bin/linker s
    [ -d "${CHROOT_DIR}/usr/lib/aarch64-linux-gnu" ] && linker=/system/bin/linker64
    s=$(tr '\0' '\n' < /proc/1/environ 2>/dev/null | sed -n 's/^LD_SHIM_LIBS=//p')
    [ -n "${s}" ] || s=$(strings "${linker}" 2>/dev/null |
        grep -E '^/[^|: ]+\|[^|: ]+\.so([: ]|$)' | head -n 1)
    printf '%s\n' "${s}" > "${CHROOT_DIR}${GPU_RUN}/shims"
    chmod 644 "${CHROOT_DIR}${GPU_RUN}/shims"
}

# Android's read-only properties, for libhybris on an Android before 8,
# where it does not read Android's property area: it knows /system/build.prop
# and, as root only, the kernel's command line, so a desktop user's program
# did not learn ro.hardware, loaded gralloc.default.so where the device's
# module is named after it (gralloc.amlogic.so), and the driver refused the
# buffers of a window. trixie-hybris-build's libhybris takes what
# /run/gpu/android.prop says over both. Serial numbers stay out: the file
# is for every user of the container.
gpu_props()
{
    local sdk
    sdk=$(getprop ro.build.version.sdk 2>/dev/null)
    if [ "${sdk:-0}" -lt 26 ]; then
        getprop 2>/dev/null |
            sed -n 's/^\[\(ro\.[^]]*\)\]: \[\(.*\)\]$/\1=\2/p' |
            grep -v -i '^[^=]*serial' > "${CHROOT_DIR}${GPU_RUN}/android.prop"
        chmod 644 "${CHROOT_DIR}${GPU_RUN}/android.prop"
    else
        rm -f "${CHROOT_DIR}${GPU_RUN}/android.prop"
    fi
    return 0
}

# Draws once through the vendor driver with libhybris, with no window, and
# says what drew it, where Android also gives it a buffer as a window needs.
# libhybris's EGL platform with no window is "null".
# trixie-hybris-build's probe draws into a pbuffer where the driver has no
# surfaceless context (a Mali-400/450), which eglinfo needs; a libhybris
# built before the probe existed is tested with eglinfo.
gpu_test_hybris()
{
    local out shims test="eglinfo -B"
    [ -x "${CHROOT_DIR}/usr/lib/hybris/trixie-hybris-probe" ] && test=/usr/lib/hybris/trixie-hybris-probe
    # set only where the ROM has shims: set and empty, it keeps some drivers
    # from loading
    shims=$(cat "${CHROOT_DIR}${GPU_RUN}/shims" 2>/dev/null)
    out=$(chroot_exec -u root "env -u DISPLAY -u LIBGL_ALWAYS_SOFTWARE HYBRIS_EGLPLATFORM=null ${shims:+HYBRIS_LD_SHIM_LIBS='${shims}'} LD_LIBRARY_PATH=/usr/lib/hybris LD_PRELOAD=/usr/lib/hybris/libtrixie-tlspad.so timeout 30 ${test}" 2>&1)
    gpu_log hybris "${out}"
    case "${out}" in
    *"llvmpipe"*|*"softpipe"*)
        return 1
    ;;
    *"OpenGL ES profile renderer: "?*)
        # The driver's OpenGL ES version, "3.2" or "2.0", for whoever needs
        # 3.0 (Chromium: etc/chromium.d/trixie-gpu).
        printf '%s\n' "${out}" | sed -n 's/^OpenGL ES profile version: OpenGL ES \([0-9][0-9.]*\).*/\1/p' |
            head -n 1 > "${CHROOT_DIR}${GPU_RUN}/gles"
        chmod 644 "${CHROOT_DIR}${GPU_RUN}/gles"
        return 0
    ;;
    esac
    return 1
}

# What a test printed, in /run/gpu/test.log, for whoever wants to know why a
# path was not taken. libhybris's lines about libraries it looked for and
# did not find are left out: there are hundreds, and they are no fault.
gpu_log()
{
    {
        echo "== $1"
        printf '%s\n' "$2" | grep -v -e 'not found' -e '^$' | tail -n 40
    } >> "${CHROOT_DIR}${GPU_RUN}/test.log"
    chmod 644 "${CHROOT_DIR}${GPU_RUN}/test.log"
}

gpu_set_mode()
{
    echo "$1" > "${CHROOT_DIR}${GPU_MODE}"
    chmod 644 "${CHROOT_DIR}${GPU_MODE}"
}

# gpu_found PATH TEST...: runs a path's test and keeps its result for the
# app's setting. "all" is do_start's: every path is being tried afresh.
gpu_found()
{
    local name="$1"
    shift
    if "$@"; then
        : > "${GPU_FOUND}/${name}"
        return 0
    fi
    # It worked with this Android and these drivers before: say so, as
    # programs would only be slower, with nothing to tell why.
    if [ -z "${all}" ] && [ -e "${GPU_FOUND}/${name}" ]; then
        msg ":: ${COMPONENT}: ${name} worked before and fails now (/run/gpu/test.log); restarting the device may help"
    fi
    rm -f "${GPU_FOUND}/${name}"
    return 1
}

# What the results in the gpu folder are for: this Android, and the drivers
# in the container.
gpu_for()
{
    getprop ro.build.fingerprint
    ls -lL "${CHROOT_DIR}"/usr/local/share/vulkan/icd.d/freedreno_icd.*.json \
        "${CHROOT_DIR}/usr/lib/hybris/libEGL.so.1" "${ENV_DIR}/bin/virgl_test_server_android" 2>/dev/null
}

gpu_try_turnip()
{
    gpu_is_adreno && gpu_turnip_ready && gpu_test_turnip
}

# Leaves Android's folders mounted where it works.
gpu_try_hybris()
{
    if ! gpu_has_blob; then
        gpu_log hybris "no OpenGL ES driver of Android's for this architecture"
        return 1
    fi
    if ! gpu_hybris_ready; then
        gpu_log hybris "libhybris is not built (trixie-hybris-build)"
        # The driver is there, libhybris is not built yet: a note for
        # the user (trixie-hybris-build makes this path live).
        : > "${CHROOT_DIR}${GPU_RUN}/hybris-available"
        chmod 644 "${CHROOT_DIR}${GPU_RUN}/hybris-available"
        return 1
    fi
    gpu_shims
    gpu_props
    gpu_ui_compat
    gpu_mount
    gpu_test_hybris && return 0
    gpu_umount
    return 1
}

do_start()
{
    local choice="${GPU_DRIVER:-auto}" all="" mode="" now
    gpu_umount
    rm -rf "${CHROOT_DIR}${GPU_RUN}"
    mkdir -p "${CHROOT_DIR}${GPU_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${GPU_RUN}"

    # "touch /etc/novirgl" in the container keeps everything in software.
    [ -e "${CHROOT_DIR}/etc/novirgl" ] && return 0

    mkdir -p "${GPU_FOUND}" && chmod 755 "${GPU_FOUND}"
    now=$(gpu_for)
    if [ "$(cat "${GPU_FOUND}/for" 2>/dev/null)" != "${now}" ]; then
        all=1
        # core/virgl's word to run its test, also where it is not used
        : > "${CHROOT_DIR}${GPU_RUN}/test-all"
    fi

    # Turnip first: the open driver, no blobs, nothing of Android's. hybris
    # next: any phone with a vendor OpenGL ES driver, which is a Mali phone,
    # an older Adreno, or one Turnip could not draw on.
    case "${choice}" in
    hybris)
        if gpu_found hybris gpu_try_hybris; then
            mode=hybris
            [ -z "${all}" ] || gpu_found turnip gpu_try_turnip
        elif gpu_found turnip gpu_try_turnip; then
            mode=turnip
        fi
    ;;
    software)
        if [ -n "${all}" ]; then
            gpu_found turnip gpu_try_turnip
            gpu_found hybris gpu_try_hybris && gpu_umount
        fi
        mode=software
    ;;
    *)
        if gpu_found turnip gpu_try_turnip; then
            mode=turnip
            if [ -n "${all}" ]; then
                gpu_found hybris gpu_try_hybris && gpu_umount
            fi
        elif gpu_found hybris gpu_try_hybris; then
            mode=hybris
        fi
    ;;
    esac
    printf '%s\n' "${now}" > "${GPU_FOUND}/for"
    chmod 644 "${GPU_FOUND}"/*

    # Without a mode it is core/virgl, which runs on its own and leaves
    # /run/virgl/ok where it works; else software. Where virgl is what the
    # setting names, core/virgl makes it the mode if its test passes.
    rm -f "${CHROOT_DIR}${GPU_MODE}"
    [ -z "${mode}" ] || gpu_set_mode "${mode}"
    return 0
}

do_stop()
{
    gpu_umount
    rm -rf "${CHROOT_DIR}${GPU_RUN}"
    return 0
}

do_status()
{
    # "in use", as core/virgl says it, where Turnip or hybris was found;
    # which, and the GPU, Status names on its GPU graph.
    msg -n ":: ${COMPONENT} ... "
    case "$(cat "${CHROOT_DIR}${GPU_MODE}" 2>/dev/null)" in
    turnip | hybris)
        msg "in use"
    ;;
    *)
        msg "not used"
    ;;
    esac
    return 0
}

do_help()
{
cat <<EOF
   Graphics through the device's GPU: Turnip and Zink on a Qualcomm phone
   with an Adreno 6xx or 7xx, then the vendor driver through libhybris (a
   Mali phone, an older Adreno), then virgl, then software. The app's GPU
   setting names one of them instead. Touch /etc/novirgl in the container to
   keep everything in software.

EOF
}