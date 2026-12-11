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
# The client's drives (Android's files) are in the home folder as Android;
# the link of the earlier name, Redirect, is taken away.
# One devilspie2 per user: each copy would act on every new window.
bash -c "sleep 5 ; [ -L $HOME/Redirect ] && rm -f $HOME/Redirect ; [ -e /run/user/$(id -u)/Redirect ] && ln -sfn /run/user/$(id -u)/Redirect $HOME/Android ; pgrep -x -u $(id -u) devilspie2 >/dev/null || exec devilspie2" &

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

# Start xfce4:
export GTK_OVERLAY_SCROLLING=0
# GTK 3 and GTK 4 programs use the image's GTK theme, Trixie.apk
# (/usr/share/themes/Trixie.apk, in adw-gtk3-dark's colours).
export GTK_THEME=Trixie.apk
export ADW_DISABLE_PORTAL=1
# A GTK 3 program's dialog is not drawn until the session's rule for dialogs
# has it where it stays (contrib/dialogs).
[ -r /usr/local/lib/libtrixie-dialogs.so ] &&
        export GTK_MODULES="/usr/local/lib/libtrixie-dialogs.so${GTK_MODULES:+:${GTK_MODULES}}"
export RUNLEVEL=3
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
export MOZ_FORCE_DISABLE_E10S=1
export MOZ_LAYERS_ALLOW_SOFTWARE_GL=1
export LIBGL_DRI2_DISABLE=true
export LIBGL_DRI3_DISABLE=true
export LIBGL_ALWAYS_SOFTWARE=1
# OpenGL through the device's GPU (virgl), on a device where Trixie.apk has
# seen it work at this start. Anywhere else programs keep software rendering.
# "touch /etc/novirgl" turns it off; "GALLIUM_DRIVER=llvmpipe PROGRAM" does
# for one program.
if [ -e /run/virgl/ok ] && [ -S /run/virgl/vtest.sock ] && [ ! -e /etc/novirgl ]; then
        export GALLIUM_DRIVER=virpipe
        export VTEST_SOCKET_NAME=/run/virgl/vtest.sock
fi

# The desktop's picture goes to Trixie.apk's own client through shared
# memory when that client is on the screen (trixie-fb says how); to any
# other client xrdp sends it, as it does when /etc/nofb is there.
[ -x /usr/local/bin/trixie-fb ] && [ ! -e /etc/nofb ] &&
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
