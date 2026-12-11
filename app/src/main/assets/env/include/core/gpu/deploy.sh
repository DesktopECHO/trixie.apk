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
#   freedreno  a Qualcomm phone: Mesa's open "msm" driver draws with the
#              device's Adreno GPU through /dev/dri/renderD128. Nothing else
#              is needed; the container already has Mesa with freedreno.
#
#   hybris     a Mali phone (or any phone whose GPU has only its vendor
#              driver): libhybris lets the container's glibc programs load
#              the Android vendor blob already on the device. No blob is
#              downloaded or copied: /system and /vendor are mounted in, and
#              the wrapper finds libGLES_*.so there. The image builds
#              libhybris with trixie-hybris-build (see contrib/hybris).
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

# /system and /vendor get mounted into the container only for hybris. On a
# freedreno device nothing in them is needed, so leave them out: less is
# mounted, and the vendor partition stays where Android put it.
gpu_mount()
{
    local src dst
    : > "${GPU_MOUNTS}"
    for src in /system /vendor
    do
        [ -d "${src}" ] || continue
        dst="${CHROOT_DIR}${src}"
        [ -d "${dst}" ] || mkdir -p "${dst}"
        if ! is_mounted "${dst}"; then
            if mount -o bind "${src}" "${dst}" 2>/dev/null; then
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
            umount "${dst}" 2>/dev/null
        fi
    done < "${GPU_MOUNTS}"
    rm -f "${GPU_MOUNTS}"
    return 0
}

# A Qualcomm phone exposes its GPU through KGSL and, for Mesa's freedreno
# driver, through the DRM render node.
gpu_is_adreno()
{
    [ -e /dev/kgsl-3d0 ] || [ -d /sys/class/kgsl ]
}

# A Mali phone has /dev/mali or /dev/mali0 and the vendor blob in /vendor.
gpu_is_mali()
{
    [ -e /dev/mali0 ] || [ -e /dev/mali ] || [ -d /sys/module/mali_kbase ] ||
        [ -d /sys/class/misc/mali0 ]
}

# Mesa's freedreno driver draws with the Adreno GPU, with no window, through
# the DRM render node. eglinfo -p surfaceless asks the driver once and prints
# what it is; success leaves it in the output.
gpu_test_freedreno()
{
    local out
    out=$(chroot_exec -u root "env -u DISPLAY -u LIBGL_ALWAYS_SOFTWARE MESA_LOADER_DRIVER_OVERRIDE=msm EGL_PLATFORM=surfaceless timeout 10 eglinfo -B -p surfaceless" 2>/dev/null)
    case "${out}" in
    *"freedreno"*|*"Adreno"*|*"msm"*)
        return 0
    ;;
    esac
    return 1
}

# The vendor blob is there, but libhybris must be built to reach it. The
# build is the image's (trixie-hybris-build, contrib/hybris): until it has
# run there is nothing that can load the blob, so the test cannot draw.
gpu_hybris_ready()
{
    [ -e "${CHROOT_DIR}/usr/lib/hybris/libhybris-egl.so" ] ||
        [ -e "${CHROOT_DIR}/usr/lib/arm-linux-gnueabihf/libhybris-egl.so" ] ||
        [ -e "${CHROOT_DIR}/usr/lib/aarch64-linux-gnu/libhybris-egl.so" ]
}

# Draws once through the vendor blob with libhybris, offscreen, and says what
# drew it. Only run when libhybris is built (gpu_hybris_ready).
gpu_test_hybris()
{
    local out
    out=$(chroot_exec -u root "env -u DISPLAY -u LIBGL_ALWAYS_SOFTWARE HYBRIS_EGLPLATFORM=surfaceless EGL_PLATFORM=surfaceless timeout 10 eglinfo -B -p surfaceless" 2>/dev/null)
    case "${out}" in
    *"Mali"*|*"Adreno"*|*"hybris"*)
        return 0
    ;;
    esac
    return 1
}

do_start()
{
    gpu_umount
    rm -rf "${CHROOT_DIR}${GPU_RUN}"
    mkdir -p "${CHROOT_DIR}${GPU_RUN}" || return 0
    chmod 755 "${CHROOT_DIR}${GPU_RUN}"

    # freedreno first: it is the direct path, no blobs, no socket.
    if gpu_is_adreno && [ -e /dev/dri/renderD128 ] && gpu_test_freedreno; then
        echo "freedreno" > "${CHROOT_DIR}${GPU_MODE}"
        chmod 644 "${CHROOT_DIR}${GPU_MODE}"
        return 0
    fi

    # hybris next, for a phone whose GPU has only its vendor driver. Mount
    # /system and /vendor so the wrapper finds the blob the device already
    # carries; nothing is downloaded.
    if gpu_is_mali; then
        gpu_mount
        if gpu_hybris_ready && gpu_test_hybris; then
            echo "hybris" > "${CHROOT_DIR}${GPU_MODE}"
            chmod 644 "${CHROOT_DIR}${GPU_MODE}"
        else
            # The blob is there but libhybris is not built yet: leave a note
            # and stay on virgl/software. The image's trixie-hybris-build
            # makes this path live.
            : > "${CHROOT_DIR}${GPU_RUN}/hybris-available"
            chmod 644 "${CHROOT_DIR}${GPU_RUN}/hybris-available"
            rm -f "${CHROOT_DIR}${GPU_MODE}"
        fi
        return 0
    fi

    # Neither Adreno nor Mali: the fallback is core/virgl, which runs on its
    # own and leaves /run/virgl/ok where it works.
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
    msg -n ":: ${COMPONENT} ... "
    if [ -e "${CHROOT_DIR}${GPU_MODE}" ]; then
        msg "$(cat "${CHROOT_DIR}${GPU_MODE}")"
    else
        msg "software (or virgl)"
    fi
    return 0
}

do_help()
{
cat <<EOF
   Graphics through the device's GPU: freedreno on a Qualcomm phone, then
   libhybris on a Mali phone, then virgl, then software. Touch /etc/novirgl
   in the container to keep everything in software.

EOF
}