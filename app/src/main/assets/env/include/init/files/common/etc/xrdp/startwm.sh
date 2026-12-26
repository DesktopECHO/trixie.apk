#!/bin/sh
# xrdp X session start script (c) 2015, 2017, 2021 mirabilos
# published under The MirOS Licence

# Rely on /etc/pam.d/xrdp-sesman using pam_env to load both
# /etc/environment and /etc/default/locale to initialise the
# locale and the user environment properly.

if test -r /etc/profile; then
        . /etc/profile
fi

if test -r ~/.profile; then
        . ~/.profile
fi

# The services are kept from the kernel's out-of-memory killer (trixie-init
# starts initd that way, and this session inherits it). A desktop program
# that uses up the memory must be stopped before them, and before Android
# itself, so the session and what it starts give that up again.
echo 200 > /proc/$$/oom_score_adj 2>/dev/null

# A session that did not end cleanly leaves xrdp's mount of the client's
# drives behind, dead, and xrdp cannot mount them again over it.
redirect="/run/user/$(id -u)/Redirect"
[ -d "$redirect" ] || fusermount3 -u -z "$redirect" 2>/dev/null

# Cleanup old AirPlay cover art:
rm -f /tmp/shairport-sync/.cache/coverart/*.jpg
# The client's drives (Android's files) are in the home folder as Redirect,
# a link to where xrdp shows them. It is made whether they are there yet or
# not: they come as a client connects, which can be long after this, as for
# the session that starts ahead of it. The link an earlier version made,
# Android, is taken away.
case "$(readlink "$HOME/Android")" in
/run/user/*/Redirect) rm -f "$HOME/Android" ;;
esac
if [ -L "$HOME/Redirect" ] || [ ! -e "$HOME/Redirect" ]; then
        ln -sfn "$redirect" "$HOME/Redirect"
fi

# One devilspie2 per user: each copy would act on every new window.
bash -c "sleep 5 ; pgrep -x -u $(id -u) devilspie2 >/dev/null || exec devilspie2" &

# Scale the desktop to the screen, so that it looks the same on every phone
# and on a computer's: its settings are made for 280 dpi, and trixie-scale
# scales Xfce, the window theme and Qt to the screen trixie-scale-inputs
# describes, the phone's (as /etc/trixie/boot finds it at every start) or,
# for a session on another computer through RDP, a desktop's. It runs only
# when that differs from what the settings were scaled for; trixie-screen-fit
# runs it again when the session moves to another screen. Settings with a
# qt.env beside them were scaled when Qt had its scale from there, not from
# Xfce's DPI: they are scaled again. Otherwise only the style sheets it
# writes (title bars, square corners) are written again, as an updated app
# may bring new rules.
if [ -x /usr/local/bin/trixie-scale ]; then
        inputs="$(/usr/local/bin/trixie-scale-inputs)"
        if [ -z "$inputs" ]; then
                :
        elif [ "$inputs" = "$(cat "$HOME/.config/trixie/scale-inputs" 2>/dev/null)" ] &&
                [ ! -e "$HOME/.config/trixie/qt.env" ]; then
                /usr/local/bin/trixie-scale --styles
        else
                /usr/local/bin/trixie-scale $inputs
        fi
fi

# The panel's CPU graph is coloured as "Fire". A user made when it was
# "Detailed" gets that here, once, in the file Xfce has not read yet (the
# panel keeps its own idea of it while it runs): afterwards it is the user's.
panel="$HOME/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml"
if [ -f "$panel" ] && [ ! -e "$HOME/.config/trixie/meter-fire" ]; then
        sed -i '/value="cpugraph"/,/<\/property>$/ s/\(name="color-mode" type="int" value="\)3"/\12"/' "$panel"
        mkdir -p "$HOME/.config/trixie" && : > "$HOME/.config/trixie/meter-fire"
fi

# Start xfce4:
export GTK_OVERLAY_SCROLLING=0
# GTK 3 and GTK 4 programs use the image's GTK theme, Trixie.apk
# (/usr/share/themes/Trixie.apk, in adw-gtk3-dark's colours).
export GTK_THEME=Trixie.apk
export ADW_DISABLE_PORTAL=1
# File managers and file dialogs do not look for drives, phones and network
# shares through gvfs's volume monitors.
export GVFS_REMOTE_VOLUME_MONITOR_IGNORE=1
# A GTK 3 program's dialog is not drawn until the session's rule for dialogs
# has it where it stays (contrib/dialogs).
[ -r /usr/local/lib/libtrixie-dialogs.so ] &&
        export GTK_MODULES="/usr/local/lib/libtrixie-dialogs.so${GTK_MODULES:+:${GTK_MODULES}}"
export RUNLEVEL=3
# Without TZ, GLib reads /etc/localtime again for every time it shows (a
# file list read it once for each row it drew); the app writes the file as
# Debian starts.
export TZ=:/etc/localtime
export PULSE_SERVER=127.0.0.1
export QT_QPA_PLATFORMTHEME=qt6ct
# Qt programs report the keyboard focus to the accessibility bus, as GTK ones
# do, so trixie-text-focus can open Android's keyboard for them too.
export QT_ACCESSIBILITY=1
export QT_LINUX_ACCESSIBILITY_ALWAYS_ON=1
export DESKTOP_SESSION=xfce
export XDG_RUNTIME_DIR=/run/user/$(id -u)
export XDG_SESSION_TYPE=x11
export XDG_SESSION_DESKTOP=xfce
export XDG_STATE_HOME=$HOME/.local/state
export XDG_SESSION_CLASS=user
export XDG_MENU_PREFIX=xfce-
export XDG_CURRENT_DESKTOP=XFCE
export XDG_CONFIG_HOME=$HOME/.config
export XDG_CACHE_HOME=$HOME/.cache
export XDG_DATA_DIRS=$HOME/.local/share:/usr/local/share:/usr/share
export XDG_DATA_HOME=$HOME/.local/share
# Which GPU path programs use. core/gpu tests the device at each start and
# writes the path it chose to /run/gpu/mode:
# - turnip (Qualcomm Adreno): Zink turns OpenGL into Vulkan for Turnip,
#   Mesa's Adreno driver.
# - anything else: virgl, where its test passed, sends OpenGL through a
#   socket to a renderer that draws with Android's own driver; otherwise
#   programs draw in software.
# - hybris (Android's driver loaded through libhybris) has OpenGL ES only,
#   and OpenGL up to 2.1 through gl4es, and is several times as fast as
#   virgl or software in a window (GPU.md has the figures), so every
#   program of the session uses it: the session sets trixie-gles's
#   variables (below). "trixie-gles --mesa PROGRAM" starts one program
#   with Mesa, on virgl or in software as set here, for a program that
#   needs OpenGL 3 or newer. The shim libraries its driver may need are
#   exported below.
# The app's GPU setting can name one of these, or:
# - virgl: as above, with Vulkan through it as well, also on an Adreno.
# - software: Mesa draws on the processor, Vulkan too.
# "touch /etc/novirgl" turns all of it off. GPU.md says how to do it for
# one program.
GPU_MODE=
[ -e /run/gpu/mode ] && GPU_MODE="$(cat /run/gpu/mode)"
GPU_SHIMS=
[ -e /run/gpu/shims ] && GPU_SHIMS="$(cat /run/gpu/shims)"
[ -n "${GPU_SHIMS}" ] && export HYBRIS_LD_SHIM_LIBS="${GPU_SHIMS}"
case "${GPU_MODE}" in
turnip)
        export GALLIUM_DRIVER=zink
        # The desktop's X server has no DRI3. Without it Mesa's GLX loads
        # Zink without Kopper, which draws but shows nothing: black
        # windows. LIBGL_KOPPER_DRI2 keeps Kopper, and Mesa's software
        # presentation lets Turnip put the frames in the window without DRI3.
        export LIBGL_KOPPER_DRI2=1
        # Mesa's EGL does the same to a window of an OpenGL ES program, and
        # LIBGL_KOPPER_DRI2 is only GLX's: named as the driver, Zink has
        # Kopper there too.
        export MESA_LOADER_DRIVER_OVERRIDE=zink
        export MESA_VK_WSI_DEBUG=sw
        ;;
*)
        # The fallback is virgl, whose own test leaves /run/virgl/ok and
        # whose virpipe driver is chosen as a software path, so Mesa does
        # not probe the hardware DRI it cannot reach.
        if [ -e /run/virgl/ok ] && [ -S /run/virgl/vtest.sock ] && [ ! -e /etc/novirgl ]; then
                export LIBGL_ALWAYS_SOFTWARE=1
                export GALLIUM_DRIVER=virpipe
                export VTEST_SOCKET_NAME=/run/virgl/vtest.sock
                # What Mesa needs to offer OpenGL ES 3 there, where the
                # test found it does (core/virgl says when).
                if [ -e /run/virgl/env ]; then
                        while read -r v; do
                                [ -n "${v}" ] && export "${v}"
                        done < /run/virgl/env
                fi
        else
                export LIBGL_ALWAYS_SOFTWARE=1
        fi
        # Vulkan through the same renderer (Venus), where its own test
        # found it works: /run/virgl/vulkan has the variables Mesa's virtio
        # Vulkan driver needs, a variable a line. Turnip is the phone's
        # Vulkan itself, so not beside it.
        if [ -e /run/virgl/vulkan ] && [ -S /run/virgl/vtest.sock ] && [ ! -e /etc/novirgl ]; then
                export VTEST_SOCKET_NAME=/run/virgl/vtest.sock
                while read -r v; do
                        [ -n "${v}" ] && export "${v}"
                done < /run/virgl/vulkan
        fi
        # The phone's own driver for the session's programs, where
        # core/gpu found libhybris working. Mesa's variables above stay,
        # for a program started with "trixie-gles --mesa". trixie-gles
        # prints nothing where the driver is not in use (/etc/novirgl).
        [ "${GPU_MODE}" = hybris ] && [ -x /usr/local/bin/trixie-gles ] &&
                eval "$(/usr/local/bin/trixie-gles --env)"
        # Chosen in the app: Vulkan goes the same way, where Turnip would
        # answer too on an Adreno.
        case "${GPU_MODE}" in
        virgl) icd=/usr/local/share/vulkan/icd.d/virtio_icd.*.json; [ -e /run/virgl/vulkan ] || icd= ;;
        software)
                # Mesa's lavapipe, where the user installed it; the file's
                # name alone leaves a program without Vulkan, not with Turnip.
                icd=/usr/share/vulkan/icd.d/lvp_icd.*json
                export VK_DRIVER_FILES=/usr/share/vulkan/icd.d/lvp_icd.json
                ;;
        *) icd= ;;
        esac
        for v in ${icd}; do
                [ -e "${v}" ] && export VK_DRIVER_FILES="${v}"
        done
        ;;
esac

# trixie-fb draws the desktop's windows, in place of Xfce's compositor
# (trixie-xfwm4 starts xfwm4 without it), unless /etc/nocompositor is
# there. The picture goes to Trixie.apk's own client through shared memory
# when that client is on the screen (trixie-fb says how); to any other
# client xrdp sends it, as it does when /etc/nofb is there. With both files
# there it has nothing to do.
[ -x /usr/local/bin/trixie-fb ] &&
        { [ ! -e /etc/nofb ] || [ ! -e /etc/nocompositor ]; } &&
        /usr/local/bin/trixie-fb >/dev/null 2>&1 &

# Default config. Not exec'd: once the session ends, as when the user logs
# out, a spare one starts for the next time the desktop is opened
# (trixie-desktop-warm), at this one's size, when the container's start
# opened the desktop and there is the memory for it.
/bin/sh /etc/X11/Xsession
status=$?
size="$(xwininfo -root 2>/dev/null | sed -n 's/^ *Width: *\([0-9]*\)$/\1/p; s/^ *Height: *\([0-9]*\)$/x\1/p' | tr -d '\n')"
[ -x /usr/local/sbin/trixie-desktop-warm ] && [ -e /run/trixie/desktop-warm ] &&
        setsid env -i PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin \
                HOME="${HOME}" /usr/local/sbin/trixie-desktop-warm --ended ${size:+--size "${size}"} \
                >/dev/null 2>&1 </dev/null &
exit "${status}"
