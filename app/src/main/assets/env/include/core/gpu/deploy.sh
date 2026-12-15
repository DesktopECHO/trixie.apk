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

GPU_RUN="/run/gpu"
GPU_MODE="${GPU_RUN}/mode"
GPU_MOUNTS="${TEMP_DIR}/gpu-mounts"

# What the vendor driver needs from Android, mounted into the container only
# for hybris: its libraries (/system, /vendor), Android 10's and later's
# libc and the runtime around it (/apex, whose packages are each a mount of
# their own), the linker's configuration (/linkerconfig), and Android 11's
# and later's binder devices (/dev/binderfs, a mount of its own, which the
# container's /dev has empty: Android's buffer allocator is reached through
# them, for a window's buffers). On a Turnip device nothing of Android's is
# needed, so nothing is mounted.
gpu_mount()
{
    local src dst
    : > "${GPU_MOUNTS}"
    for src in /system /vendor /apex /linkerconfig /dev/binderfs
    do
        [ -d "${src}" ] || continue
        dst="${CHROOT_DIR}${src}"
        [ -d "${dst}" ] || mkdir -p "${dst}"
        if ! is_mounted "${dst}"; then
            if mount -o rbind "${src}" "${dst}" 2>/dev/null; then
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
# says what drew it. libhybris's EGL platform with no window is "null".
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

do_start()
{
    gpu_umount
    rm -rf "${CHROOT_DIR}${GPU_RUN}"
    mkdir -p "${CHROOT_DIR}${GPU_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${GPU_RUN}"

    # "touch /etc/novirgl" in the container keeps everything in software.
    [ -e "${CHROOT_DIR}/etc/novirgl" ] && return 0

    # Turnip first: the open driver, no blobs, nothing of Android's.
    if gpu_is_adreno && gpu_turnip_ready && gpu_test_turnip; then
        gpu_set_mode turnip
        return 0
    fi

    # hybris next: any phone with a vendor OpenGL ES driver, which is a Mali
    # phone, an older Adreno, or one Turnip could not draw on.
    if gpu_has_blob; then
        if gpu_hybris_ready; then
            gpu_shims
            gpu_props
            gpu_ui_compat
            gpu_mount
            if gpu_test_hybris; then
                gpu_set_mode hybris
                return 0
            fi
            gpu_umount
        else
            gpu_log hybris "libhybris is not built (trixie-hybris-build)"
            # The driver is there, libhybris is not built yet: a note for
            # the user (trixie-hybris-build makes this path live).
            : > "${CHROOT_DIR}${GPU_RUN}/hybris-available"
            chmod 644 "${CHROOT_DIR}${GPU_RUN}/hybris-available"
        fi
    else
        gpu_log hybris "no OpenGL ES driver of Android's for this architecture"
    fi

    # The fallback is core/virgl, which runs on its own and leaves
    # /run/virgl/ok where it works; else software.
    rm -f "${CHROOT_DIR}${GPU_MODE}"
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
   Mali phone, an older Adreno), then virgl, then software. Touch
   /etc/novirgl in the container to keep everything in software.

EOF
}