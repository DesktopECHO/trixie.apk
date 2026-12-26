#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
# initd (https://github.com/EdwardLab/initd) is the container's init system.
# It runs systemd unit files, and its systemctl is the container's systemctl.
# It is in the container as a Debian package, trixie-init, which this
# component installs (contrib/trixie-init builds it). The services' units
# belong to the container's image; this component also brings the two hooks
# run around them, /etc/trixie/boot and /etc/trixie/local, and Trixie's own
# scripts (files/common), and starts and stops them.

INIT_FILES="${INCLUDE_DIR}/init/files"
INIT_CTL="/usr/sbin/trixie-init"
# Where a container had it before trixie-init was a package
INIT_CTL_OLD="/usr/local/sbin/trixie-init"
# The version and sum of the trixie-init package a container has
INIT_STAMP="/usr/share/trixie-init/build"

# Which build of initd the container runs. The container's own programs
# say: byte 5 of an ELF file is 1 for 32-bit and 2 for 64-bit. A profile's
# architecture setting can be wrong for an image that was imported.
init_arch_dir()
{
    local file class
    for file in /bin/sh /usr/bin/env /bin/busybox /sbin/init; do
        [ -f "${CHROOT_DIR}${file}" ] || continue
        class=$(dd if="${CHROOT_DIR}${file}" bs=1 skip=4 count=1 2>/dev/null | od -An -tu1 | tr -d ' ')
        case "${class}" in
        1) echo "armv7"; return 0 ;;
        2) echo "arm64"; return 0 ;;
        esac
    done
    case "${ARCH}" in
    arm64|aarch64|arm_64) echo "arm64" ;;
    arm|armel|armhf|armhfp|armv7*) echo "armv7" ;;
    *) return 1 ;;
    esac
}

# init_kernel_older MAJOR MINOR: true when the kernel is older than
# MAJOR.MINOR ("5.4.280-qgki" is older than 5.8).
init_kernel_older()
{
    local release major minor
    release=$(uname -r)
    major=${release%%.*}
    minor=${release#*.}
    minor=${minor%%[!0-9]*}
    case "${major}${minor}" in
    ''|*[!0-9]*) return 1 ;;
    esac
    [ "${major}" -lt "$1" ] || { [ "${major}" -eq "$1" ] && [ "${minor}" -lt "$2" ]; }
}

# init_copy SOURCE PATH-IN-CONTAINER MODE
# Copies only a file that differs, and moves it into place, so a program
# that is running can be replaced. A folder it makes is readable by every
# user, whatever the umask of the shell that runs it: the desktop user reads
# some of these files.
init_copy()
{
    local src="$1" dst="${CHROOT_DIR}$2" mode="$3"
    if [ ! -e "${src}" ]; then
        msg "${src} is missing."
        return 1
    fi
    if [ ! -L "${dst}" ] && cmp -s "${src}" "${dst}" 2>/dev/null; then
        return 0
    fi
    (umask 022 && mkdir -p "${dst%/*}") || return 1
    rm -f "${dst}.new"
    cp "${src}" "${dst}.new" && chmod "${mode}" "${dst}.new" && mv -f "${dst}.new" "${dst}"
}

# init_preload LIBRARY on|off: LIBRARY listed in the container's
# /etc/ld.so.preload, where every program loads it, or not. "on" lists it
# only where the container has it.
init_preload()
{
    local lib="$1" list="${CHROOT_DIR}/etc/ld.so.preload"
    if [ "$2" = on ] && [ -f "${CHROOT_DIR}${lib}" ]; then
        grep -qx "${lib}" "${list}" 2>/dev/null || echo "${lib}" >> "${list}"
    elif grep -qx "${lib}" "${list}" 2>/dev/null; then
        grep -vx "${lib}" "${list}" > "${list}.new"
        chmod 644 "${list}.new" && mv -f "${list}.new" "${list}"
    fi
    return 0
}

# init_session_preload LIBRARY: LIBRARY in the environment of xrdp's sessions,
# by sesman.ini, which sesman reads as it starts. An LD_PRELOAD somebody else
# put there stays, and so does the file where it has no such section.
init_session_preload()
{
    local lib="$1" ini="${CHROOT_DIR}/etc/xrdp/sesman.ini"
    [ -f "${CHROOT_DIR}${lib}" ] && [ -f "${ini}" ] || return 0
    grep -q '^[[:space:]]*LD_PRELOAD=' "${ini}" && return 0
    grep -q '^\[SessionVariables\]' "${ini}" || return 0
    sed "s|^\[SessionVariables\].*|&\nLD_PRELOAD=${lib}|" "${ini}" > "${ini}.new" &&
        chmod 644 "${ini}.new" && mv -f "${ini}.new" "${ini}"
    return 0
}

# init_libs ARCH: Trixie's small libraries (libtrixie-*.so), which the app
# brings built for each architecture (contrib/libs/build.sh),
# into the container's /usr/local/lib. Each one's LIB.source here, and
# trixie-NAME.built beside its sources in the container, is the SHA-256 of
# the sources it was built from (trixie-NAME.c, .needs, .gives); one is
# copied only when it was built from the sources this app brings, and the
# container's was not, so a container has a new library with no compiler,
# and a library built in the container from the same sources
# (trixie-lib-build) stays as it is. The first 2.0 kept LIB.source in the
# container's /usr/local/lib too, where ldconfig took it for a broken library
# and said so whenever apt ran it: it moves.
init_libs()
{
    local pre src lib want have built old
    for pre in "${INIT_FILES}/$1"/usr/local/lib/libtrixie-*.so; do
        [ -f "${pre}" ] || continue
        lib="${pre##*/}"
        src="${INIT_FILES}/common/usr/local/src/trixie/${lib#lib}"
        src="${src%.so}"
        built="/usr/local/src/trixie/${src##*/}.built"
        old="${CHROOT_DIR}/usr/local/lib/${lib}.source"
        [ ! -f "${old}" ] || mv -f "${old}" "${CHROOT_DIR}${built}"
        want=$(cat "${src}.c" "${src}.needs" "${src}.gives" 2>/dev/null | sha256sum | cut -d' ' -f1)
        if [ "$(cat "${pre}.source" 2>/dev/null)" != "${want}" ]; then
            msg "${lib}: the app's is not built from its sources; not copied."
            continue
        fi
        have=$(cat "${CHROOT_DIR}${built}" 2>/dev/null)
        [ "${have}" = "${want}" ] && [ -f "${CHROOT_DIR}/usr/local/lib/${lib}" ] && continue
        init_copy "${pre}" "/usr/local/lib/${lib}" 644 || return 1
        init_copy "${pre}.source" "${built}" 644 || return 1
    done
    return 0
}

# init_package ARCH: the trixie-init package (contrib/trixie-init), which has
# initd, its systemctl and what goes with them, installed in the container
# with its own dpkg, where the container's is another than the one the app
# brings. A package of a higher version stays: it was installed by hand, or
# by a newer app. Where dpkg fails (an apt that is running has it locked), a
# container that has a working one starts with that, and the next start tries
# again (INIT_AGAIN).
init_package()
{
    local deb="${INIT_FILES}/$1/trixie-init.deb" want have tmp works=""
    local env="/usr/bin/env -i HOME=/root LC_ALL=C DEBIAN_FRONTEND=noninteractive \
        PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
    want=$(cat "${INIT_FILES}/$1/trixie-init.build" 2>/dev/null)
    if [ ! -f "${deb}" ] || [ -z "${want}" ]; then
        msg "${deb} is missing."
        return 1
    fi
    have=$(cat "${CHROOT_DIR}${INIT_STAMP}" 2>/dev/null)
    # (a link at systemctl is an older app's, to a program that is gone)
    if [ -x "${CHROOT_DIR}/usr/sbin/initd" ] && [ -x "${CHROOT_DIR}${INIT_CTL}" ] &&
        [ -f "${CHROOT_DIR}/usr/bin/systemctl" ] && [ ! -L "${CHROOT_DIR}/usr/bin/systemctl" ]; then
        works=1
        [ "${have}" = "${want}" ] && return 0
        if [ -n "${have}" ] &&
            chroot_exec ${env} dpkg --compare-versions "${have%% *}" gt "${want%% *}"; then
            msg "trixie-init ${have%% *} in the container is newer than the app's ${want%% *}: it stays."
            return 0
        fi
    fi
    tmp="/var/cache/trixie-init.deb"
    (umask 022 && mkdir -p "${CHROOT_DIR}/var/cache") &&
        cp "${deb}" "${CHROOT_DIR}${tmp}" || return 1
    msg "Installing trixie-init ${want%% *} in the container ..."
    # A package it needs that is gone, or half upgraded, does not keep the
    # container from starting (--force-depends). systemd-sysv, or an older
    # trixie-init, makes way for it.
    if ! chroot_exec ${env} dpkg --force-depends --force-downgrade --force-unsafe-io \
        -i "${tmp}" > "${ENV_DIR}/trixie-init.log" 2>&1; then
        cat "${ENV_DIR}/trixie-init.log"
        rm -f "${CHROOT_DIR}${tmp}"
        msg "trixie-init could not be installed in the container."
        [ -n "${works}" ] && [ -x "${CHROOT_DIR}/usr/sbin/initd" ] &&
            [ -x "${CHROOT_DIR}${INIT_CTL}" ] || return 1
        msg "It starts with the one it has."
        INIT_AGAIN=1
        return 0
    fi
    rm -f "${CHROOT_DIR}${tmp}" "${ENV_DIR}/trixie-init.log"
    return 0
}

# Puts the init system (init_package) and Trixie's own scripts in the
# container, at every start, so the container always has those of the
# Trixie.apk that starts it.
init_install()
{
    local arch dst src
    arch=$(init_arch_dir) || { msg "initd is not built for ${ARCH}."; return 1; }
    # What the container's programs are, armv7 (32-bit) or arm64, for the
    # app's Export dialog, which suggests trixie32.tar.gz or trixie.tar.gz.
    [ "$(cat "${ENV_DIR}/userspace" 2>/dev/null)" = "${arch}" ] ||
        echo "${arch}" > "${ENV_DIR}/userspace"

    # Trixie's own programs: the desktop session's (startwm.sh, the scaling,
    # the keyboard, the windows, Chromium, the sound), the glue to Android
    # (mDNS, the network groups, power, the PAM helper that lets the app's
    # client log in) and NextcloudPi's installer, here
    # rather than in the image, so a new app brings new ones without a new
    # image. A program the user puts in /usr/local is left alone.
    for src in "${INIT_FILES}"/common/usr/local/bin/* "${INIT_FILES}"/common/usr/local/sbin/*; do
        init_copy "${src}" "${src#"${INIT_FILES}/common"}" 755 || return 1
    done
    # The source of Trixie's libraries and the lists of what each takes and
    # gives, which trixie-lib-build builds them from.
    for src in "${INIT_FILES}"/common/usr/local/src/trixie/*; do
        init_copy "${src}" "${src#"${INIT_FILES}/common"}" 644 || return 1
    done
    # Those libraries, built: the ones /etc/ld.so.preload lists below.
    init_libs "${arch}" || return 1
    # xrdp answers every program that asks for the clipboard (contrib/clip).
    init_session_preload /usr/local/lib/libtrixie-clip.so
    init_copy "${INIT_FILES}/common/etc/xrdp/startwm.sh" /etc/xrdp/startwm.sh 755 || return 1
    init_copy "${INIT_FILES}/common/etc/xrdp/reconnectwm.sh" /etc/xrdp/reconnectwm.sh 755 || return 1
    # Android apps in windows: the desktop's user starts scrcpy's server on
    # Android through sudo, and hears which apps ask for the keyboard, and
    # the menu follows the apps Android has.
    init_copy "${INIT_FILES}/common/etc/sudoers.d/trixie-scrcpy" /etc/sudoers.d/trixie-scrcpy 440 || return 1
    init_copy "${INIT_FILES}/common/etc/cron.d/trixie-android-apps" /etc/cron.d/trixie-android-apps 644 || return 1
    # Windows that are not maximized turn with the device, which only root
    # can ask Android about (trixie-turn-windows, trixie-android-rotation).
    init_copy "${INIT_FILES}/common/etc/sudoers.d/trixie-rotation" /etc/sudoers.d/trixie-rotation 440 || return 1
    # The Whisker menu's power-off and restart buttons ask Android, as root
    # (trixie-power).
    init_copy "${INIT_FILES}/common/etc/sudoers.d/trixie-power" /etc/sudoers.d/trixie-power 440 || return 1
    # The menu's Android category (etc/xdg/menus in the image) and the icon
    # of the category and of an app that has none.
    init_copy "${INIT_FILES}/common/usr/local/share/desktop-directories/trixie-android.directory" \
        /usr/local/share/desktop-directories/trixie-android.directory 644 || return 1
    init_copy "${INIT_FILES}/common/usr/local/share/icons/hicolor/256x256/apps/trixie-android.png" \
        /usr/local/share/icons/hicolor/256x256/apps/trixie-android.png 644 || return 1
    # The hostname service (org.freedesktop.hostname1), started by the bus.
    init_copy "${INIT_FILES}/common/usr/local/share/dbus-1/system-services/org.freedesktop.hostname1.service" \
        /usr/local/share/dbus-1/system-services/org.freedesktop.hostname1.service 644 || return 1
    # The chassis it reports, handset or tablet (the app's TRIXIE_CHASSIS),
    # where /etc/machine-info names none.
    if [ -n "${TRIXIE_CHASSIS}" ] && ! grep -q '^CHASSIS=' "${CHROOT_DIR}/etc/machine-info" 2>/dev/null; then
        echo "CHASSIS=${TRIXIE_CHASSIS}" >> "${CHROOT_DIR}/etc/machine-info" || return 1
        chmod 644 "${CHROOT_DIR}/etc/machine-info"
    fi
    # The menu's "Device Info" (trixie-status).
    init_copy "${INIT_FILES}/common/usr/local/share/applications/trixie-status.desktop" \
        /usr/local/share/applications/trixie-status.desktop 644 || return 1
    # The session's own helpers start as soon as its bus does, not with
    # the other autostart entries after Xfce's programs.
    init_copy "${INIT_FILES}/common/etc/X11/Xsession.d/80trixie-gles" /etc/X11/Xsession.d/80trixie-gles 644 || return 1
    init_copy "${INIT_FILES}/common/etc/X11/Xsession.d/96trixie-early" /etc/X11/Xsession.d/96trixie-early 644 || return 1
    # Xfce starts its window manager, settings, panel and desktop together
    # (the image has the same file).
    init_copy "${INIT_FILES}/common/etc/xdg/xfce4/xfconf/xfce-perchannel-xml/xfce4-session.xml" \
        /etc/xdg/xfce4/xfconf/xfce-perchannel-xml/xfce4-session.xml 644 || return 1
    # Chromium's Memory Saver on, at Maximum, and Google as its search
    # engine, as recommended policies the user can change in Chromium's
    # Settings.
    init_copy "${INIT_FILES}/common/etc/chromium/policies/recommended/trixie.json" /etc/chromium/policies/recommended/trixie.json 644 || return 1
    # Chromium's page zoom, font size and theme, set in the profile of
    # whoever starts it: Chromium's start script reads this, and it runs
    # trixie-chromium-defaults. And libtrixie-touch.so, for touches in its
    # pages. Only where Chromium is installed.
    if [ -d "${CHROOT_DIR}/etc/chromium.d" ]; then
        init_copy "${INIT_FILES}/common/etc/chromium.d/trixie-defaults" /etc/chromium.d/trixie-defaults 644 || return 1
        init_copy "${INIT_FILES}/common/etc/chromium.d/trixie-touch" /etc/chromium.d/trixie-touch 644 || return 1
        init_copy "${INIT_FILES}/common/etc/chromium.d/trixie-dark" /etc/chromium.d/trixie-dark 644 || return 1
        # A new tab is Trixie's own page, without the strip Chromium puts
        # under one (trixie-newtab).
        for src in "${INIT_FILES}"/common/usr/local/share/trixie-newtab/*; do
            init_copy "${src}" "${src#"${INIT_FILES}/common"}" 644 || return 1
        done
        init_copy "${INIT_FILES}/common/etc/chromium/policies/managed/trixie-newtab.json" \
            /etc/chromium/policies/managed/trixie-newtab.json 644 || return 1
        init_copy "${INIT_FILES}/common/etc/chromium.d/trixie-newtab" /etc/chromium.d/trixie-newtab 644 || return 1
        # The address bar's right-click menu keeps its short names through an
        # update of Chromium (trixie-chromium-menu).
        init_copy "${INIT_FILES}/common/etc/apt/apt.conf.d/90trixie-chromium-menu" \
            /etc/apt/apt.conf.d/90trixie-chromium-menu 644 || return 1
    fi
    # Debian's 32-bit Chromium starts in a fraction of the time once its
    # references are settled (trixie-chromium-link): at the container's next
    # start (/etc/trixie/local), and after each update, as apt ends.
    if [ "${arch}" = "armv7" ]; then
        init_copy "${INIT_FILES}/armv7/usr/local/bin/trixie-chromium-link" /usr/local/bin/trixie-chromium-link 755 || return 1
        init_copy "${INIT_FILES}/common/etc/apt/apt.conf.d/90trixie-chromium-link" \
            /etc/apt/apt.conf.d/90trixie-chromium-link 644 || return 1
    fi
    # apt keeps its network after an update of Debian's base-passwd
    # (init_apt_group does it at a start).
    init_copy "${INIT_FILES}/common/etc/apt/apt.conf.d/90trixie-apt-network" \
        /etc/apt/apt.conf.d/90trixie-apt-network 644 || return 1
    # QTerminal, qt6ct and the terminal start through trixie-qt, at the
    # desktop's scale.
    for dst in qterminal qt6ct x-terminal-emulator; do
        [ "$(readlink "${CHROOT_DIR}/usr/local/bin/${dst}" 2>/dev/null)" = "trixie-qt" ] ||
            ln -sfn trixie-qt "${CHROOT_DIR}/usr/local/bin/${dst}"
    done
    # The hooks: boot runs before initd at a start (it sets the container
    # and the device up) and last at a stop, local once every service is up
    # (it opens the desktop) and first at a stop, so a new app brings new
    # ones without a new image. What a user adds goes in /etc/rc.local and
    # /etc/rc.shutdown, which local runs.
    init_copy "${INIT_FILES}/common/etc/trixie/boot" /etc/trixie/boot 755 || return 1
    init_copy "${INIT_FILES}/common/etc/trixie/local" /etc/trixie/local 755 || return 1
    # The app's Android user ID, by which trixie-fb knows the desktop client
    # it hands the desktop's picture to.
    local app_uid
    app_uid=$(stat -c %u "${ENV_DIR}" 2>/dev/null)
    case "${app_uid}" in
    ''|*[!0-9]*) rm -f "${CHROOT_DIR}/etc/trixie/app-uid" ;;
    *)
        [ "$(cat "${CHROOT_DIR}/etc/trixie/app-uid" 2>/dev/null)" = "${app_uid}" ] ||
            echo "${app_uid}" > "${CHROOT_DIR}/etc/trixie/app-uid"
        chmod 644 "${CHROOT_DIR}/etc/trixie/app-uid"
        ;;
    esac
    init_copy "${INIT_FILES}/common/usr/lib/systemd/system/pihole-FTL.service.d/trixie-unbound.conf" /usr/lib/systemd/system/pihole-FTL.service.d/trixie-unbound.conf 644 || return 1
    init_copy "${INIT_FILES}/common/usr/lib/systemd/system/ssh.service.d/trixie-early.conf" /usr/lib/systemd/system/ssh.service.d/trixie-early.conf 644 || return 1
    # xrdp.service runs a second xrdp for the app's own client, on
    # 127.0.0.1 without encryption (trixie-xrdp).
    init_copy "${INIT_FILES}/common/usr/lib/systemd/system/xrdp.service.d/trixie-local.conf" /usr/lib/systemd/system/xrdp.service.d/trixie-local.conf 644 || return 1
    # logind sees no virtual terminals (trixie-logind).
    init_copy "${INIT_FILES}/common/usr/lib/systemd/system/android-systemd-logind.service.d/trixie-no-vt.conf" /usr/lib/systemd/system/android-systemd-logind.service.d/trixie-no-vt.conf 644 || return 1

    # Trixie's libraries are the image's, built in it from their source
    # (trixie-lib-build, contrib/image/tools/to-initd.sh). Which of them
    # every program preloads depends on the device's kernel, so it is set
    # here, at every start. One the image does not have is not listed.
    #
    # A 32-bit container answers "armv7l" to uname(), not the 64-bit
    # kernel's "aarch64" or "armv8l", so programs that pick a binary by it
    # (Nextcloud's notify_push) pick the 32-bit one (contrib/uname).
    [ "${arch}" = "armv7" ] && init_preload /usr/local/lib/libtrixie-uname.so on
    # statx() gives the mount ID that Debian forky's systemd requires and
    # kernels older than 5.8 leave out; without it systemd's own programs,
    # and every package that runs them as it is installed, fail
    # (contrib/statx).
    if init_kernel_older 5 8; then
        init_preload /usr/local/lib/libtrixie-statx.so on
    else
        init_preload /usr/local/lib/libtrixie-statx.so off
    fi
    # pidfds, which Debian forky's systemd requires for logins (pam_systemd,
    # logind) and kernels older than 5.3 do not have, and on kernels without
    # cgroup v2 (before 4.5) the cgroup2 line of /proc/PID/cgroup that
    # journald and logind read (contrib/pidfd).
    if init_kernel_older 5 3; then
        init_preload /usr/local/lib/libtrixie-pidfd.so on
    else
        init_preload /usr/local/lib/libtrixie-pidfd.so off
    fi
    # arc4random() for programs that ask for it inside a sandbox, where
    # glibc, on a kernel older than 3.17 (no getrandom()), cannot open
    # /dev/urandom and ends the program: OpenSSH's sshd-auth, which closed
    # every SSH connection before the key exchange (contrib/random).
    if init_kernel_older 3 17; then
        init_preload /usr/local/lib/libtrixie-random.so on
    else
        init_preload /usr/local/lib/libtrixie-random.so off
    fi
    # systemd's file locks, of a kind the kernel has from 3.15 on: without
    # them systemd-sysusers cannot lock /etc/passwd, and an upgrade of dbus
    # or openssh-server fails (contrib/lock).
    if init_kernel_older 3 15; then
        init_preload /usr/local/lib/libtrixie-lock.so on
    else
        init_preload /usr/local/lib/libtrixie-lock.so off
    fi
    # The memory glycin, which reads pictures for GTK in Debian forky, puts
    # them in, of a kind the kernel has from 3.17 on: without it no icon
    # loads there, and Xfce ends as it starts (contrib/memfd).
    if init_kernel_older 3 17; then
        init_preload /usr/local/lib/libtrixie-memfd.so on
    else
        init_preload /usr/local/lib/libtrixie-memfd.so off
    fi
    # A wait with no end, which glibc in a 32-bit container fails at once on
    # a kernel older than 5.1 (no futex_time64): Mesa's Vulkan windows gave
    # up before their first picture (contrib/time64).
    if [ "${arch}" = "armv7" ] && init_kernel_older 5 1; then
        init_preload /usr/local/lib/libtrixie-time64.so on
    else
        init_preload /usr/local/lib/libtrixie-time64.so off
    fi

    # The init system, last: dpkg, as every program, loads the libraries
    # listed above, and forky's needs them on an old kernel.
    init_package "${arch}"
}

do_install()
{
    msg ":: Installing ${COMPONENT} ... "
    init_install || return 1
}

# trixie-init runs as root with a clean environment, not through "su - root":
# su opens a login session (pam_systemd, logind), and "stop" stops D-Bus
# before su could close it, which logged "pam_systemd: Failed to connect to
# system bus" at every stop. DESKTOP is what a start does with the desktop
# (cli.sh start -d): open, warm or none.
init_ctl()
{
    chroot_exec /usr/bin/env -i HOME=/root \
        PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
        DESKTOP="${DESKTOP:-open}" \
        "${INIT_CTL}" "$1"
}

# Android's names for the device, its chip and its memory, kept where the
# container can read them (/var/lib/trixie/soc): its Status names the
# device, the processor and the memory's type from them
# (trixie-status --cpu, which the container's boot runs), and nothing in the
# container has to ask Android.
init_soc()
{
    mkdir -p "${CHROOT_DIR}/var/lib/trixie" || return 0
    local all
    all=$(getprop 2>/dev/null)
    {
        printf '%s\n' "${all}" | awk 'BEGIN {
            n = split("ro.product.manufacturer ro.product.model ro.soc.manufacturer ro.soc.model " \
                "ro.mediatek.platform ro.chipname ro.board.platform ro.hardware", name, " ")
        } {
            at = index($0, "]: [")
            if (at) value[substr($0, 2, at - 2)] = substr($0, at + 4, length($0) - at - 4)
        } END { for (i = 1; i <= n; i++) print name[i] "=" value[name[i]] }'
        # and what it says of its memory ("ro.boot.hardware.ddr: 4GB,Micron,
        # LPDDR4X" on some): its type, where one of these names it
        # ("ddr" starting a part of the name, not a Bluetooth "bdaddr")
        printf '%s\n' "${all}" | grep -iE '^\[([^]]*[._])?(ddr|dram)[^]]*\]' |
            sed 's/^\[\([^]]*\)\]: \[\(.*\)\]$/\1=\2/'
    } > "${CHROOT_DIR}/var/lib/trixie/soc"
    chmod 644 "${CHROOT_DIR}/var/lib/trixie/soc"
    return 0
}

# Root in Android's network groups, before the first service starts, as every
# service and root's shells take their groups from here (chroot_exec in cli.sh).
init_root_groups()
{
    local group missing=""
    for group in aid_net_bt aid_net_bt_admin aid_inet aid_net_raw aid_net_admin; do
        grep -q "^${group}:" "${CHROOT_DIR}/etc/group" || continue
        grep -qE "^${group}:[^:]*:[^:]*:(.*,)?root(,|\$)" "${CHROOT_DIR}/etc/group" ||
            missing="${missing}${missing:+,}${group}"
    done
    [ -z "${missing}" ] || chroot_exec /usr/sbin/usermod -a -G "${missing}" root
}

# aid_inet as the main group of _apt, the user apt downloads as: apt gives up
# every other group, and Android gives the network to aid_inet alone. Debian's
# base-passwd sets the group back to nogroup when it is updated; the hook
# 90trixie-apt-network puts it right as apt ends, and this does where that
# happened without the hook.
init_apt_group()
{
    local want have
    want=$(sed -n 's/^aid_inet:[^:]*:\([0-9]*\):.*/\1/p' "${CHROOT_DIR}/etc/group" 2>/dev/null)
    have=$(sed -n 's/^_apt:[^:]*:[^:]*:\([0-9]*\):.*/\1/p' "${CHROOT_DIR}/etc/passwd" 2>/dev/null)
    [ -n "${want}" ] && [ -n "${have}" ] && [ "${have}" != "${want}" ] || return 0
    chroot_exec /usr/sbin/usermod -g aid_inet _apt
}

# init_state: what init_install puts in the container and the app's own it
# comes from, each with its size and the times it was written and changed,
# and what else init_install goes by. The same list at a start as after the
# last one means there is nothing to put in, and takes three programs, where
# comparing file by file took some two hundred.
init_state()
{
    echo "$(cat "${ENV_DIR}/version" "${ENV_DIR}/userspace" 2>/dev/null) $(uname -r) ${ARCH} ${CHROOT_DIR} $(stat -c %u "${ENV_DIR}" 2>/dev/null)"
    {
        find "${INIT_FILES}" -type f
        echo "${INCLUDE_DIR}/init/deploy.sh"
    } | sed -e p -e "s|^${INIT_FILES}/[^/]*/|${CHROOT_DIR}/|" | {
        cat
        printf "${CHROOT_DIR}%s\n" /etc/ld.so.preload /etc/trixie/app-uid /etc/chromium.d \
            /usr/bin/systemctl /usr/sbin/initd "${INIT_CTL}" "${INIT_STAMP}" /usr/local/bin/qterminal \
            /usr/local/bin/qt6ct /usr/local/bin/x-terminal-emulator
    } | tr '\n' '\0' | xargs -0 stat -c '%n %s %Y %Z' 2>/dev/null
}

do_start()
{
    local state="${ENV_DIR}/init-state"
    if [ ! -s "${state}" ] || [ "$(cat "${state}" 2>/dev/null)" != "$(init_state)" ]; then
        rm -f "${state}"
        INIT_AGAIN=""
        init_install || return 1
        [ -n "${INIT_AGAIN}" ] || init_state > "${state}"
    fi
    init_soc
    init_root_groups
    init_apt_group
    init_ctl start
}

do_stop()
{
    local ctl="${INIT_CTL}"
    # started by an app from before the package, and not yet by this one
    [ -x "${CHROOT_DIR}${ctl}" ] || ctl="${INIT_CTL_OLD}"
    local INIT_CTL="${ctl}"
    [ -x "${CHROOT_DIR}${INIT_CTL}" ] || return 0
    init_ctl stop
}

do_status()
{
    msg -n ":: ${COMPONENT} ... "
    [ -S "${CHROOT_DIR}/run/initd.sock" ]
    is_ok "stopped" "started"
    return 0
}

do_help()
{
cat <<EOF
   The container's init system is initd, which runs systemd unit files:
   enable a service with "systemctl enable NAME" in the container. A start
   runs /etc/trixie/boot, starts initd and every enabled unit, then runs
   /etc/trixie/local; a stop does the reverse.

EOF
}
