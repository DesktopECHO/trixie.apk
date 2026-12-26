#!/bin/sh
# to-initd.sh FOLDER
#
# Run in the container, as root, with the container stopped (initd not
# running). FOLDER holds this folder's files (contrib/image) at their paths.
#
# Turns Trixie's Debian image from its SysV start (init scripts, rc?.d links,
# a boot script in /etc/init.d, loops in cron) into the one Trixie.apk
# runs: initd with systemd units (the app brings initd, the hooks
# /etc/trixie/boot and /etc/trixie/local, and Trixie's own scripts in
# /usr/local/bin, /usr/local/sbin and /etc/xrdp/startwm.sh). It can be run
# again; a second run changes nothing.
#
# Everything here is the same on an arm64 and an armhf image, but for the
# libraries built for each (arm64/ and armhf/ in FOLDER).

# In Debian's shell: started as "sh to-initd.sh" from a root shell of
# Android's, whose PATH has Android's sh (mksh) first, it ran in that one,
# which keeps here-documents in files in a TMPDIR the container does not
# have, and so wrote empty files.
if [ -n "${KSH_VERSION:-}" ] && [ -x /bin/sh ] && [ -z "${TO_INITD_SH:-}" ]; then
    TO_INITD_SH=1 exec /bin/sh "$0" "$@"
fi

PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
# Folders this script makes are for every user to read, whatever the shell
# it is run from has set (a root shell on Android can have 077).
umask 022
export PATH LC_ALL=C DEBIAN_FRONTEND=noninteractive
SRC="${1:?Usage: to-initd.sh FOLDER}"
UNITS=/etc/systemd/system
WANTS="${UNITS}/multi-user.target.wants"

say() { echo ":: $*"; }

if [ -S /run/initd.sock ]; then
    echo "The container is running: stop it first." >&2
    exit 1
fi
# This script does not install the base image's packages. Install them with apt
# first (see "Packages" in README.md).
# Check the status: dpkg-query -W also succeeds for packages that are not
# installed but that dpkg knows by name.
installed() {
    [ "$(dpkg-query -W -f '${db:Status-Status}' "$1" 2>/dev/null)" = installed ]
}
missing=
for package in trixie-init xfce4-notifyd fonts-cascadia-code vulkan-tools \
    xarchiver 7zip bzip2 gvfs-fuse wsdd polkitd pkexec packagekit \
    packagekit-tools; do
    installed "${package}" || missing="${missing} ${package}"
done
if [ -n "${missing}" ]; then
    echo "Missing packages, install them with apt first:${missing}" >&2
    exit 1
fi

# 1. The image's files.
say "Files"
put() { # PATH MODE
    mkdir -p "$(dirname "/$1")" || exit 1
    if ! cmp -s "${SRC}/$1" "/$1"; then
        cp "${SRC}/$1" "/$1.new" && chmod "$2" "/$1.new" && chown 0:0 "/$1.new" && mv -f "/$1.new" "/$1" || exit 1
        echo "   /$1"
    fi
    chmod "$2" "/$1"
}
put etc/X11/xrdp/xorg.conf 644
put etc/chromium.d/trixie-gpu 644
put etc/systemd/system/android-pulseaudio.service 644
# The host name on mDNS, which avahi-daemon does not publish itself (see
# android-mdns, which the app brings, and publish-addresses below).
put etc/systemd/system/android-mdns.service 644
# shairport-sync's unit, which starts it once PulseAudio is up.
put etc/systemd/system/shairport-sync.service 644
put etc/xdg/xfce4/xfconf/xfce-perchannel-xml/xfce4-session.xml 644
# Thunar's defaults for a user who has not set them: the order of the
# detailed list's columns.
put etc/xdg/xfce4/xfconf/xfce-perchannel-xml/thunar.xml 644
# Chromium's two entries in the menu: Mobile, with Chromium's icon, first
# among the favourites, then Desktop with the other.
put usr/share/applications/chromium3.desktop 644
put usr/share/applications/chromium2.desktop 644
# Pi-hole's web interface, in Chromium (Mobile) as that entry opens it.
put usr/share/applications/pi-hole.desktop 644
put usr/local/sbin/sysprep 755
put etc/dpkg/dpkg.cfg.d/01-trixie-nodoc 644
put etc/shairport-sync.conf 644
put etc/apt/sources.list.d/backports.sources 644
put etc/apt/preferences.d/android 644
put etc/apt/preferences.d/trixie-chromium 644
put etc/apt/apt.conf.d/90trixie-keep-settings 644
# Only on an armhf image: a library that gives every program a getentropy()
# for kernels older than 3.17 (contrib/getentropy), listed first in
# /etc/ld.so.preload. (Trixie.apk adds its libtrixie-uname.so to that file at
# every start.)
if [ "$(dpkg --print-architecture)" = "armhf" ]; then
    shim=usr/local/lib/libgetentropy_shim.so
    if ! cmp -s "${SRC}/armhf/${shim}" "/${shim}"; then
        mkdir -p /usr/local/lib &&
            cp "${SRC}/armhf/${shim}" "/${shim}.new" && chown 0:0 "/${shim}.new" &&
            mv -f "/${shim}.new" "/${shim}" || exit 1
        echo "   /${shim}"
    fi
    chmod 755 "/${shim}"
    grep -qx "/${shim}" /etc/ld.so.preload 2>/dev/null || {
        { echo "/${shim}"; cat /etc/ld.so.preload 2>/dev/null; } > /etc/ld.so.preload.new &&
            mv -f /etc/ld.so.preload.new /etc/ld.so.preload && chmod 644 /etc/ld.so.preload
    }
fi
# System V shared memory, which Android's kernels leave out, for every
# program: X's MIT-SHM rests on it, so without it Chromium sends each frame
# to the X server through its socket. The library is the one built for the
# image's architecture (arm64/ or armhf/ in FOLDER, from contrib/shm), listed
# last in /etc/ld.so.preload.
shm=usr/local/lib/libtrixie-shm.so
shmsrc="${SRC}/$(dpkg --print-architecture)/${shm}"
[ -f "${shmsrc}" ] || { echo "${shmsrc} is missing" >&2; exit 1; }
if ! cmp -s "${shmsrc}" "/${shm}"; then
    mkdir -p /usr/local/lib &&
        cp "${shmsrc}" "/${shm}.new" && chown 0:0 "/${shm}.new" &&
        chmod 755 "/${shm}.new" && mv -f "/${shm}.new" "/${shm}" || exit 1
    echo "   /${shm}"
fi
grep -qx "/${shm}" /etc/ld.so.preload 2>/dev/null || {
    { cat /etc/ld.so.preload 2>/dev/null; echo "/${shm}"; } > /etc/ld.so.preload.new &&
        chmod 644 /etc/ld.so.preload.new && mv -f /etc/ld.so.preload.new /etc/ld.so.preload
}
# Android's apps in windows of the desktop: trixie-scrcpy, Ika's scrcpy
# packaged for the image's architecture (arm64/ or armhf/ in FOLDER, from
# contrib/scrcpy/build.sh), with what it needs from Debian (SDL 3, FFmpeg,
# socat). The scripts that use it (android-app, trixie-adb,
# trixie-scrcpy-server, trixie-android-apps) come with the app. The package
# file is kept beside it, so a run with the same one installs nothing.
scrcpy=usr/local/share/trixie/trixie-scrcpy.deb
scrcpysrc="${SRC}/$(dpkg --print-architecture)/${scrcpy}"
[ -f "${scrcpysrc}" ] || { echo "${scrcpysrc} is missing" >&2; exit 1; }
if ! cmp -s "${scrcpysrc}" "/${scrcpy}" || ! dpkg-query -W -f '${Status}' trixie-scrcpy 2>/dev/null | grep -q "ok installed"; then
    say "trixie-scrcpy"
    # apt installs a file only by a name that ends in .deb
    new=usr/local/share/trixie/trixie-scrcpy-new.deb
    mkdir -p /usr/local/share/trixie &&
        cp "${scrcpysrc}" "/${new}" && chown 0:0 "/${new}" &&
        chmod 644 "/${new}" || exit 1
    # sysprep empties the package lists. --reinstall: a package built again
    # has the same version, which apt would leave as it is
    apt-get -q update &&
        apt-get install -y -q --reinstall --no-install-recommends "/${new}" &&
        mv -f "/${new}" "/${scrcpy}" || {
            rm -f "/${new}"
            echo "trixie-scrcpy could not be installed" >&2
            exit 1
        }
fi
# Chromium 150, the last version whose full screen stays (README.md, "Chromium
# stays at 150"): etc/apt/preferences.d/trixie-chromium holds it. Debian's
# mirrors have only the newest, so its packages come from Debian's archive of
# every version, by their SHA-1 (the name they have there), and are checked
# by SHA-256.
chromiumver=$(sed -n 's/^Pin: version //p' /etc/apt/preferences.d/trixie-chromium)
case "$(dpkg --print-architecture)" in
arm64) chromiumdebs="
chromium 8625237183afbca9ebe42cb8f21e23d7f9bb38ba 3d47f0d4d043a73d6ad410dcb4b5a5ac42a6217ea3ca2bd18f2d7ad2f2f0c867
chromium-common 95811219f30d4202f85a34efdab98b45577e570b 295771412ad06034a7b4ea2de24b5a49ab0642c1d12dd72f0855b8a1a06d7a4f
chromium-sandbox 5213ab9ca08cea6b9e0433abae0065f1d08ce8d9 906b2354d05e0d73c73fd6410f8dfe7048ce1625f076e8956ea77f913f7d5316" ;;
armhf) chromiumdebs="
chromium 487d31c9a95976d2e57cc795ce029479c2f4711e 20917f59cecdb7227839b9fe40e8d5127328f48e6a11bc44ace9e306cc94316f
chromium-common b44ab0db847b8035f145781a038954cdd655d3a0 33f49540a61e65ddca79e468da9752efcd2ed0ecf27cc5c7baf767e2016ad5af
chromium-sandbox 9604e87d7e69e80884cab8ed2c81d30adfe4fa05 ce2bc9efd2ff5cf3f8663530e90e7ba22ba5959ba5f13a925ffd7c97a9bac5ad" ;;
*) chromiumdebs= ;;
esac
if [ -n "${chromiumdebs}" ] &&
   [ "$(dpkg-query -W -f '${Version} ${Status}' chromium 2>/dev/null)" != "${chromiumver} install ok installed" ]; then
    say "Chromium ${chromiumver}"
    # apt reads a package file as its sandbox user
    ctmp=$(mktemp -d /var/tmp/trixie-chromium.XXXXXX) && chmod 755 "${ctmp}" || exit 1
    echo "${chromiumdebs}" | while read -r name sha1 sha256; do
        [ -n "${name}" ] || continue
        curl -fsSL -o "${ctmp}/${name}.deb" "https://snapshot.debian.org/file/${sha1}" &&
            echo "${sha256}  ${ctmp}/${name}.deb" | sha256sum -c --quiet &&
            chmod 644 "${ctmp}/${name}.deb" || exit 1
    done &&
        apt-get -q update &&
        apt-get install -y -q --allow-downgrades --no-install-recommends "${ctmp}"/*.deb || {
            rm -rf "${ctmp}"
            echo "Chromium ${chromiumver} could not be installed" >&2
            exit 1
        }
    rm -rf "${ctmp}"
fi
# Resources, GNOME's system monitor, which Debian does not package: built for
# the image's architecture by contrib/resources/build.sh, and kept as
# trixie-scrcpy is. apt brings what it needs from Debian (libadwaita).
resources=usr/local/share/trixie/gnome-resources.deb
resourcessrc="${SRC}/$(dpkg --print-architecture)/${resources}"
[ -f "${resourcessrc}" ] || { echo "${resourcessrc} is missing" >&2; exit 1; }
if ! cmp -s "${resourcessrc}" "/${resources}" || ! dpkg-query -W -f '${Status}' gnome-resources 2>/dev/null | grep -q "ok installed"; then
    say "Resources"
    new=usr/local/share/trixie/gnome-resources-new.deb
    mkdir -p /usr/local/share/trixie &&
        cp "${resourcessrc}" "/${new}" && chown 0:0 "/${new}" &&
        chmod 644 "/${new}" || exit 1
    apt-get -q update &&
        apt-get install -y -q --reinstall --no-install-recommends "/${new}" &&
        mv -f "/${new}" "/${resources}" || {
            rm -f "/${new}"
            echo "gnome-resources could not be installed" >&2
            exit 1
        }
fi
# Its launcher has an icon of its own in an image that has one,
# trixie-resources (the image has the file, this folder does not): a copy of
# the package's entry in /usr/local/share, which comes first in
# XDG_DATA_DIRS, as the icon theme has an icon under the package's name.
entry=share/applications/org.gnome.Resources.desktop
if [ -f /usr/local/share/icons/hicolor/64x64/apps/trixie-resources.png ]; then
    mkdir -p /usr/local/share/applications &&
        sed 's/^Icon=.*/Icon=trixie-resources/' "/usr/${entry}" > "/usr/local/${entry}.new" &&
        grep -q '^Icon=trixie-resources$' "/usr/local/${entry}.new" || exit 1
    if cmp -s "/usr/local/${entry}.new" "/usr/local/${entry}"; then
        rm -f "/usr/local/${entry}.new"
    else
        chmod 644 "/usr/local/${entry}.new" && chown 0:0 "/usr/local/${entry}.new" &&
            mv -f "/usr/local/${entry}.new" "/usr/local/${entry}" || exit 1
        echo "   /usr/local/${entry}"
    fi
fi
# No SSH login as root, by password or key.
sed -i -e 's/^#*PermitRootLogin .*/PermitRootLogin no/' /etc/ssh/sshd_config
put etc/chromium.d/default-flags 644
put etc/chromium.d/trixie-keyboard 644
put etc/chromium.d/trixie-scrollbars 644
put etc/chromium.d/trixie-touch-ui 644
put etc/chromium.d/trixie-sandbox 644
put etc/chromium/policies/managed/trixie.json 644
# Chromium in the window manager's title bar, as every other window: its own
# draws the header bar's buttons and a border, and chromium-fs maximizes
# only a window with the window manager's. A new profile takes the setting
# from here; the user can turn it off in Chromium's appearance settings.
python3 - <<'PY'
import json
path = "/etc/chromium/master_preferences"
with open(path) as f:
    prefs = json.load(f)
# Font size "Large" and the theme "Classic" (Settings, Appearance), no AI Mode
# button in the address bar, no home button and a nearly black new tab, as the app's
# trixie-chromium-defaults sets them, here and in every user's profile: a
# new image has them before its first start.
web = prefs.setdefault("webkit", {}).setdefault("webprefs", {})
large = {"default_font_size": 20, "default_fixed_font_size": 17}
look = prefs.setdefault("extensions", {}).setdefault("theme", {})
bar = prefs.setdefault("omnibox", {})
tab = prefs.setdefault("ntp", {})
if prefs.setdefault("browser", {}).get("custom_chrome_frame") is not False or \
        any(web.get(key) != value for key, value in large.items()) or \
        look.get("system_theme") != 0 or \
        bar.get("show_ai_mode_omnibox_button") is not False or \
        prefs["browser"].get("show_home_button") is not False or \
        tab.get("custom_background_local_to_device") is not True:
    prefs["browser"]["custom_chrome_frame"] = False
    web.update(large)
    look["system_theme"] = 0
    bar["show_ai_mode_omnibox_button"] = False
    prefs["browser"]["show_home_button"] = False
    tab["custom_background_local_to_device"] = True
    with open(path + ".new", "w") as f:
        json.dump(prefs, f, indent=2)
        f.write("\n")
    import os
    os.replace(path + ".new", path)
    print("   " + path)
PY
put etc/fonts/conf.d/30-trixie-fonts.conf 644
# The desktop session: what starts the scripts that fit it to the screen and
# to Android's keyboard, and its sound (the app brings the scripts). The
# user's home is made from /etc/skel when the app makes the user, after
# sysprep removed it. About Xfce is out of the menu, and with it the
# wrapper and the window rule that fitted it to a phone.
put etc/xdg/autostart/pulseaudio-xrdp.desktop 644
# Disables the package's autostart entry. It loads module-x11-publish, which a
# system-wide PulseAudio does not allow, and logged an error at every login.
put etc/xdg/autostart/pulseaudio.desktop 644
put etc/xdg/autostart/trixie-screen-fit.desktop 644
put etc/xdg/autostart/trixie-text-focus.desktop 644
put etc/skel/.config/devilspie2/fit_dialogs.lua 644
put etc/skel/.config/devilspie2/maximize_all.lua 644

# The panel as a new user gets it. A click on its CPU graph opens the
# application menu: the graph has no setting for "nothing", and with no
# command it starts xfce4-taskmanager, htop or top, htop in a terminal here.
# The graph is 8 wide. The panel is at the top left, locked there, in the
# title bars' grey. A panel that runs writes its own settings back when it
# stops, so a user who has one sets these in the panel's properties.
put etc/skel/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml 664
# Files the arm64 and the armhf image had in different states: one content
# for both.
put etc/logrotate.d/apt 644
put etc/logrotate.d/dpkg 644
put etc/xrdp/pulse/default.pa 644
put etc/xdg/menus/xfce-applications.menu 644
put etc/shells 644
put etc/locale.conf 644
put etc/apt/sources.list.d/debian.sources 644
put etc/pam.d/xrdp-sesman 644
put etc/xrdp/seat0.env 644
put etc/polkit-1/rules.d/49-trixie.rules 644
put etc/environment 644
put etc/cron.d/pihole 644
# root's crontab, which holds no job: its heading names the moment it was
# installed, which differed. Its group is set with the other cron files below.
put var/spool/cron/crontabs/root 600

# 2. Settings in files that stay the image's own.
say "Settings"
# Frames: H.264, which computers that connect through RDP get, at 30 a
# second: the least time between two frames is 33 ms, and the H.264 encoder
# is told the same, so a remote session leaves the phone's cores to its
# programs. The encoder uses as many threads as the device has cores
# (threads = 0): a frame takes the same work, and is ready sooner. RemoteFX,
# which the app's own client takes, and the other paths keep xrdp's own
# timing, 32 ms and 40 ms.
sed -i -e 's/^rfx_frame_interval=.*/rfx_frame_interval=32/' \
       -e 's/^h264_frame_interval=.*/h264_frame_interval=33/' \
       -e 's/^normal_frame_interval=.*/normal_frame_interval=40/' \
       -e 's/^enable_token_login=.*/enable_token_login=false/' /etc/xrdp/xrdp.ini
sed -i -e '/^\[x264.default\]/,/^\[/ s/^fps_num *=.*/fps_num = 30/' \
       -e '/^\[x264.default\]/,/^\[/ s/^fps_den *=.*/fps_den = 1/' \
       -e '/^\[x264.default\]/,/^\[/ s/^threads *=.*/threads = 0/' /etc/xrdp/gfx.toml
# The loops that kept PulseAudio running and restarted Avahi: a unit with
# Restart= does the first, and nothing needs the second under initd.
sed -i -e '/^@reboot root while true; do pgrep -x pulseaudio/d' \
       -e '/^@reboot root while true; do tail -n1 \/tmp\/shairport-sync.log/d' /etc/crontab
# Unfocused windows, and windows being moved or resized, are drawn opaque:
# see-through ones are harder to read on a phone, and every change behind
# them has to be blended and sent again.
sed -i -e 's/\(name="inactive_opacity" type="int" value="\)[0-9]*"/\1100"/' \
       -e 's/\(name="move_opacity" type="int" value="\)[0-9]*"/\1100"/' \
       -e 's/\(name="resize_opacity" type="int" value="\)[0-9]*"/\1100"/' \
       /etc/skel/.config/xfce4/xfconf/xfce-perchannel-xml/xfwm4.xml
# The desktop's wallpaper is the dark grey of the Whisker menu's list of
# programs (#1d1d20, the theme's view_bg_color), with no picture, from a new user's first session on (trixie-screen-fit sets the
# same once for a user there is). One made black before is made grey.
desktop=/etc/skel/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-desktop.xml
grep -q 'name="image-style"' "${desktop}" 2>/dev/null ||
	sed -i -e '/name="last-image"/a\
          <property name="image-style" type="int" value="0"/>\
          <property name="color-style" type="int" value="0"/>\
          <property name="rgba1" type="array">\
            <value type="double" value="0.113725"/>\
            <value type="double" value="0.113725"/>\
            <value type="double" value="0.125490"/>\
            <value type="double" value="1"/>\
          </property>' "${desktop}" 2>/dev/null
sed -i -e '/name="rgba1"/{n;s/value="0"/value="0.113725"/;n;s/value="0"/value="0.113725"/;n;s/value="0"/value="0.125490"/}' \
	"${desktop}" 2>/dev/null
# A second compositor and its session entry: xfwm4 composites, and on a
# tablet fastcompmgr drew video slower than xfwm4 does. Then the two entries
# that started the AirPlay receiver with the desktop session and stopped it
# as the session ended: shairport-sync is a service now (below), with or
# without a desktop session.
rm -f /usr/local/bin/fastcompmgr /etc/xdg/autostart/fastcompmgr.desktop
rm -f /etc/xdg/autostart/shairport.desktop \
      "/etc/skel/.config/autostart/Shairport Exit.desktop" /usr/local/bin/shs
rm -f /usr/local/bin/xfce4-about /etc/skel/.config/devilspie2/xfce4_about.lua
# What differed between the arm64 and the armhf image, set to one state.
# Leftovers of how the images were made:
rm -f /usr/bin/qemu-arm-static /usr/share/backgrounds/AndroidInit.sh \
      /usr/local/bin/chromium-fs.orig /usr/local/bin/chromium-mfs.orig \
      /etc/chromium/master_preferences.dpkg-dist /etc/ca-certificates.conf.dpkg-old \
      /root/*.pre-* /root/.lesshst /root/.wget-hsts /root/.bash_history /.bash_history /bash_history
rm -rf /etc/adjtime /root/.gconf /etc/pihole/versions.??????
# Packages that are installed or were only for a build, a second copy of
# xorgxrdp's, files nothing uses, and root's copies of two session entries
# that /etc/skel no longer has.
rm -rf /deb /var/local/trixie-xrdp
rm -f /opt/adw-gtk3_*.deb /opt/rdp.service /etc/xrdp/pulse/default.pa.dpkg-dist \
      /usr/local/bin/xfce4-settings-manager.disabled \
      "/root/.config/autostart/RDC Exit.desktop" "/root/.config/autostart/Shairport Exit.desktop"
# PulseAudio's secret: in /etc/skel every user of every install had the same
# one. PulseAudio makes a user's own.
rm -f /etc/skel/.config/pulse/cookie
# Style rules an earlier Trixie.apk put in a container at every start, which
# are the image's own now (gtk.css, below). The folder stays: it keeps the
# trixie-scrcpy package installed above.
rm -f /usr/local/share/trixie/gtk-3.0.css /usr/local/share/trixie/gtk-4.0.css
# The armhf image's own build of libgcrypt20 (1.11.0-80~droid): Debian's,
# without ARM assembly. Debian's works on every device (kernels from 3.10,
# whose getentropy() libgetentropy_shim.so gives) and gets security updates.
if dpkg-query -W -f '${Version}' libgcrypt20 2>/dev/null | grep -q '~droid$'; then
    gcrypt=$(apt-cache madison libgcrypt20 | awk -F' [|] ' '$2 !~ /~droid$/ { print $2; exit }')
    [ -n "${gcrypt}" ] && apt-get install -y -q --allow-downgrades -o APT::Sandbox::User=root "libgcrypt20=${gcrypt}" >/dev/null
fi
# Debian's state where the images differed: apt's log folder as apt makes it,
# dpkg's access method as a new Debian has it, and no backups ucf made or
# folder udisks left.
chmod 755 /var/log/apt
[ -e /var/lib/dpkg/cmethopt ] || echo "apt apt" > /var/lib/dpkg/cmethopt
rm -f /var/lib/ucf/hashfile.[0-9]* /var/lib/ucf/registry.[0-9]*
rm -rf /var/lib/udisks2
# Empty folders only one image had, which nothing installs: /android, and
# one Chromium made for extensions.
rmdir /android /usr/share/chromium/extensions 2>/dev/null
# A range of sub-ids for D-Bus's user, which only one image had.
sed -i -e '/^messagebus:/d' /etc/subuid /etc/subgid
# A line that kept Avahi to one network interface, from a test.
sed -i -e '/^allow-interfaces=wlan0$/d' /etc/avahi/avahi-daemon.conf
# Avahi publishes no addresses, so that no reverse names (Android 14 claims
# them): android-mdns publishes the host name's address without one.
sed -i -e 's/^#\{0,1\}publish-addresses=.*/publish-addresses=no/' /etc/avahi/avahi-daemon.conf
# Windows sends mDNS replies with a TTL of 1. With check-response-ttl=yes Avahi
# drops them, and .local names of Windows computers do not resolve.
sed -i -e 's/^#\{0,1\}check-response-ttl=.*/check-response-ttl=no/' /etc/avahi/avahi-daemon.conf
# Unbound, Pi-hole's resolver, with the image's own settings (see the file):
# DNS over TLS to Quad9 and Cloudflare with their certificates checked, and
# messages to the journal (journalctl -u unbound) instead of
# /var/log/unbound.log. A PulseAudio a client starts logs to the journal too,
# not to /tmp/pulseaudio.log.
put etc/unbound/unbound.conf.d/pihole.conf 644
rm -f /var/log/unbound.log
sed -i -e 's|^extra-arguments = -v --log-target=file:/tmp/pulseaudio.log |extra-arguments = --log-target=journal |' /etc/pulse/client.conf
# PulseAudio runs as a system service: the per-user start file is put aside.
[ -e /etc/pulse/default.pa ] && mv -f /etc/pulse/default.pa /etc/pulse/default.pa_
chmod 755 /etc/trixie /var/lib/AccountsService/icons /var/lib/AccountsService/users 2>/dev/null
chmod 700 /etc/skel/.local/share/keyrings 2>/dev/null
chmod 600 /etc/skel/.local/share/keyrings/Default_keyring.keyring 2>/dev/null
chmod 664 /etc/skel/.local/share/keyrings/default 2>/dev/null
# System users and groups have the same numbers in both images. They were
# given out in a different order as the images were made.
renumber() { # NAME NUMBER, a group and the user of that name if there is one
    old=$(getent group "$1" | cut -d: -f3)
    [ -n "${old}" ] && [ "${old}" != "$2" ] || return 0
    sed -i -e "s/^$1:\([^:]*\):${old}:/$1:\1:$2:/" /etc/group
    sed -i -e "s/^$1:\([^:]*\):${old}:${old}:/$1:\1:$2:$2:/" /etc/passwd
    echo "   $1 is ${2} (was ${old})"
}
for pair in systemd-network:998 input:997 sgx:996 clock:995 kvm:994 render:993; do
    renumber "${pair%%:*}" "${pair##*:}"
done
# and systemd-network stands before input in the list, as in the arm64 image
if [ "$(grep -n '^systemd-network:' /etc/group | cut -d: -f1)" -gt "$(grep -n '^input:' /etc/group | cut -d: -f1)" ] 2>/dev/null; then
    line=$(grep '^systemd-network:' /etc/group)
    sed -i -e '/^systemd-network:/d' /etc/group
    sed -i -e "/^input:/i ${line}" /etc/group
fi
chown systemd-network:systemd-network /var/lib/systemd/network 2>/dev/null
# Two files had lost their group: cron's and D-Bus's (chgrp takes the set-id
# bits away, so the modes are set again).
chgrp crontab /usr/bin/crontab /var/spool/cron/crontabs /var/spool/cron/crontabs/* 2>/dev/null
chmod 2755 /usr/bin/crontab; chmod 1730 /var/spool/cron/crontabs
chgrp messagebus /usr/lib/dbus-1.0/dbus-daemon-launch-helper && chmod 4754 /usr/lib/dbus-1.0/dbus-daemon-launch-helper
# Translations, which 01-trixie-nodoc keeps out from now on.
find /usr/share/locale -mindepth 1 -maxdepth 1 ! -name locale.alias -exec rm -rf {} +
# Free fonts in place of Microsoft's, which may not be passed on: Selawik for
# Segoe UI, and Cascadia Mono for Consolas (both under the SIL Open Font
# License). Selawik is Microsoft's own free stand-in for Segoe UI, with its
# metrics; it comes from Microsoft's release, with its licence from the same
# repository, both checked against their hashes. The settings that name the
# old fonts name the new ones, and etc/fonts/conf.d/30-trixie-fonts.conf
# gives the new ones to whatever still asks for the old.
SELAWIK_URL=https://github.com/microsoft/Selawik/releases/download/1.01/Selawik_Release.zip
SELAWIK_SHA256=3f62c51e05e3b5a1e6241cf92a371f0be2ea1183aa87b30718bbd40832a8d423
SELAWIK_LICENSE_URL=https://raw.githubusercontent.com/microsoft/Selawik/89362e84731d1f5777fa078fd4d5ebbd339e4378/LICENSE.txt
SELAWIK_LICENSE_SHA256=77b7c2506d4efb22e09c8ccf10159f4956eab3ef7c007fef95de136bcf45300c
# Wrapper that runs wsdd on IPv4 only. gvfs uses it to find Windows computers.
put usr/local/bin/wsdd 755
# The two programs of the menu whose entries do not ask for the startup
# notification, by which the panel shows that a program is starting
# (trixie-text-focus's Starting): their entries again, with it, which
# /usr/local has before /usr.
mkdir -p /usr/local/share/applications
for entry in qterminal htop; do
    [ -f "/usr/share/applications/${entry}.desktop" ] || continue
    sed -e '/^StartupNotify=/d' -e '/^\[Desktop Entry\]/a StartupNotify=true' \
        "/usr/share/applications/${entry}.desktop" \
        > "/usr/local/share/applications/${entry}.desktop"
    chmod 644 "/usr/local/share/applications/${entry}.desktop"
done
SELAWIK=/usr/local/share/fonts/selawik
if [ ! -f "${SELAWIK}/selawk.ttf" ]; then
    zip=$(mktemp)
    curl -fsSL -o "${zip}" "${SELAWIK_URL}" || exit 1
    echo "${SELAWIK_SHA256}  ${zip}" | sha256sum -c --quiet - || exit 1
    licence=$(mktemp)
    curl -fsSL -o "${licence}" "${SELAWIK_LICENSE_URL}" || exit 1
    echo "${SELAWIK_LICENSE_SHA256}  ${licence}" | sha256sum -c --quiet - || exit 1
    mkdir -p "${SELAWIK}"
    python3 - "${zip}" "${SELAWIK}" <<'PY' || exit 1
import os, sys, zipfile
src, dest = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(src) as z:
    for name in z.namelist():
        base = os.path.basename(name)
        if base.endswith(".ttf"):
            with open(os.path.join(dest, base), "wb") as f:
                f.write(z.read(name))
PY
    mv "${licence}" "${SELAWIK}/LICENSE.txt"
    rm -f "${zip}"
    chmod 755 /usr/local/share/fonts "${SELAWIK}"
    chmod 644 "${SELAWIK}"/*
fi
rm -rf /usr/share/fonts/truetype/Android
fc-cache -f >/dev/null 2>&1
for cfg in /etc/skel/.config; do
    xml="${cfg}/xfce4/xfconf/xfce-perchannel-xml"
    sed -i -e 's/value="Segoe UI \([0-9]*\)"/value="Selawik \1"/' \
           -e 's/value="Consolas \([0-9]*\)"/value="Cascadia Mono \1"/' "${xml}/xsettings.xml"
    sed -i -e 's/value="Segoe UI Bold \([0-9]*\)"/value="Selawik Bold \1"/' "${xml}/xfwm4.xml"
    sed -i -e 's/^fixed="Consolas,/fixed="Cascadia Mono,/' \
           -e 's/^general="Segoe UI,/general="Selawik,/' "${cfg}/qt6ct/qt6ct.conf"
    # and no frame in the accent colour around the terminal that has the
    # focus: one terminal fills the window. No menu bar either: a
    # right-click has "Toggle Menu" to bring it back.
    sed -i -e 's/^fontFamily=Consolas$/fontFamily=Cascadia Mono/' \
           -e 's/^highlightCurrentTerminal=.*/highlightCurrentTerminal=false/' \
           -e 's/^MenuVisible=.*/MenuVisible=false/' \
        "${cfg}/qterminal.org/qterminal.ini"
done
# A new user's text is at 12, not 11: GTK's and Qt's general font. The GNOME
# programs (the text editor for one) keep their fonts in a database of their
# own, which is the image's file: the same fonts, at the same sizes.
sed -i -e 's/\(name="FontName" type="string" value="Selawik\) 11"/\1 12"/' \
    /etc/skel/.config/xfce4/xfconf/xfce-perchannel-xml/xsettings.xml
sed -i -e 's/^general="Selawik,11,/general="Selawik,12,/' /etc/skel/.config/qt6ct/qt6ct.conf
# One look for every toolkit, in the GTK theme's colours (adw-gtk3-dark):
# the window theme's title bars, the panel, GTK 3 and 4, and Qt. Qt programs
# get the theme's palette and a style sheet that draws their widgets as
# GTK's (the menu bar and menus as large as GTK's), no icons on a dialog's
# buttons, and no underlined letters in names (the Alt key's shortcuts), as
# GTK shows them only while Alt is held.
put usr/local/share/qt6ct/colors/trixie-adw.conf 644
put usr/local/share/qt6ct/qss/trixie-adw.qss 644
for png in "${SRC}"/usr/local/share/qt6ct/qss/trixie-adw/*.png; do
    put "usr/local/share/qt6ct/qss/trixie-adw/${png##*/}" 644
done
# The GTK theme is /usr/share/themes/Trixie.apk, adw-gtk3-dark's files in
# a theme of their own with no window theme in it, where GTK 2 looks too
# (GTK 2 looks only in /usr/share/themes and ~/.themes). The images had its
# files in /usr/share/themes/Default, beside xfwm4's own window theme (the
# package's folder), and a link to that folder as
# /usr/local/share/themes/adw-gtk3-dark, as GTK 4 has a built-in theme
# called Default that it takes over one of that name. So Appearance listed
# one theme twice, both "Default", and with "Set matching Xfwm4 theme"
# choosing either set xfwm4's unscaled title bars. Its files move to their
# own folder, beside the image's window theme (below); only xfwm4's own
# window theme, the package's, stays in Default.
ADW=/usr/share/themes/Trixie.apk
for old in /usr/local/share/themes/adw-gtk3-dark /usr/share/themes/adw-gtk3-dark; do
    if [ -L "${old}" ]; then
        rm -f "${old}"
    elif [ -d "${old}" ]; then
        if [ -e "${ADW}" ]; then
            rm -rf "${old}"
        else
            mv "${old}" "${ADW}" || exit 1
        fi
    fi
done
mkdir -p "${ADW}"
for dir in gtk-2.0 gtk-3.0 gtk-4.0; do
    [ -f "/usr/share/themes/Default/${dir}/gtk.css" ] || [ -f "/usr/share/themes/Default/${dir}/gtkrc" ] || continue
    rm -rf "${ADW}/${dir}"
    mkdir -p "${ADW}/${dir}"
    # Every file but a package's (libgtk-3-common owns the gtk-3.0 folder).
    for file in "/usr/share/themes/Default/${dir}"/* "/usr/share/themes/Default/${dir}"/.[!.]*; do
        [ -e "${file}" ] || continue
        dpkg -S "${file}" >/dev/null 2>&1 && continue
        mv "${file}" "${ADW}/${dir}/" || exit 1
    done
    dpkg -S "/usr/share/themes/Default/${dir}" >/dev/null 2>&1 ||
        rmdir "/usr/share/themes/Default/${dir}" 2>/dev/null
    echo "   moved the GTK theme's ${dir} to ${ADW}"
done
dpkg -S /usr/share/themes/Default/index.theme >/dev/null 2>&1 || rm -f /usr/share/themes/Default/index.theme
cat > "${ADW}/index.theme.new" <<'THEME'
[X-GNOME-Metatheme]
Name=Trixie.apk
Type=X-GNOME-Metatheme
Comment=Trixie.apk's GTK theme, adw-gtk3-dark
Encoding=UTF-8
GtkTheme=Trixie.apk
THEME
mv -f "${ADW}/index.theme.new" "${ADW}/index.theme"
chmod -R u=rwX,go=rX "${ADW}"
for cfg in /etc/skel/.config; do
    sed -i -e 's/\(name="ThemeName" type="string" value="\)\(Default\|adw-gtk3-dark\)"/\1Trixie.apk"/' \
        "${cfg}/xfce4/xfconf/xfce-perchannel-xml/xsettings.xml"
    # Choosing a style in Appearance leaves the window theme alone: it is
    # the image's, which trixie-scale sizes for the panel.
    sed -i -e 's/\(name="SyncThemes" type="bool" value="\)true"/\1false"/' \
        "${cfg}/xfce4/xfconf/xfce-perchannel-xml/xsettings.xml"
    sed -i -e 's|^color_scheme_path=.*|color_scheme_path=/usr/local/share/qt6ct/colors/trixie-adw.conf|' \
           -e 's/^custom_palette=.*/custom_palette=true/' \
           -e 's/^style=.*/style=Fusion/' \
           -e 's/^dialog_buttons_have_icons=.*/dialog_buttons_have_icons=0/' \
           -e 's/^underline_shortcut=.*/underline_shortcut=0/' \
           -e '/^stylesheets=/{/trixie-adw\.qss/!s|$|, /usr/local/share/qt6ct/qss/trixie-adw.qss|;}' \
        "${cfg}/qt6ct/qt6ct.conf"
done
put etc/skel/.config/dconf/user 664
# A dialog to open or save a file has to be narrower than the screen, or the
# window manager does not maximize it (fit_dialogs.lua) and its buttons are
# off the screen. Its search field asks for the width of 45 letters, shown or
# not: gtk.css halves that field's text, and the database above leaves the
# Size and Type columns out of the list.
put etc/skel/.config/gtk-3.0/gtk.css 664
put etc/skel/.config/gtk-3.0/trixie-headerbar.css 664
put etc/skel/.config/gtk-4.0/gtk.css 664
put etc/skel/.config/gtk-4.0/trixie-headerbar.css 664
put etc/skel/.config/gtk-4.0/settings.ini 664
# The glyphs of the header bars' title buttons, which trixie-headerbar.css
# draws as the window theme's (trixie-scale writes it for the screen).
for name in close maximize minimize restore; do
    put "usr/local/share/icons/hicolor/scalable/actions/trixie-title-${name}-symbolic.svg" 644
done
# Log Out (red) and Disconnect (yellow), the last two entries of the menu
# and of the panel menu's favourites. Log Out is xfce4-session's launcher
# with its own icon, in /usr/local/share, which comes first in
# XDG_DATA_DIRS; Disconnect runs xrdp-dis, which closes the RDP connection
# and leaves the session running for the next one.
put usr/local/share/applications/xfce4-session-logout.desktop 644
put usr/local/share/applications/trixie-disconnect.desktop 644
put usr/local/share/icons/hicolor/scalable/apps/trixie-logout.svg 644
put usr/local/share/icons/hicolor/scalable/apps/trixie-disconnect.svg 644
# The menus menulibre left in /etc/skel and the users' homes list the top
# level's entries one by one: Disconnect goes in before Log Out there too.
for menu in /etc/skel/.config/menus/xfce-applications.menu \
            /home/*/.config/menus/xfce-applications.menu; do
    [ -f "${menu}" ] || continue
    grep -q 'trixie-disconnect.desktop' "${menu}" && continue
    sed -i -e '/<Filename>xfce4-about.desktop<\/Filename>/{n;s|^\([[:space:]]*\)<Filename>xfce4-session-logout.desktop</Filename>|\1<Filename>trixie-disconnect.desktop</Filename>\n&|}' "${menu}" &&
        grep -q 'trixie-disconnect.desktop' "${menu}" && echo "   ${menu}: Disconnect"
done
# Their categories too: Android, the phone's apps, first, so that the
# Whisker menu shows it just below All Applications; one after Accessories,
# from an older image, is moved.
for menu in /etc/skel/.config/menus/xfce-applications.menu \
            /home/*/.config/menus/xfce-applications.menu; do
    [ -f "${menu}" ] || continue
    grep -B1 '<Menuname>Accessories</Menuname>' "${menu}" |
        grep -q '<Menuname>Android</Menuname>' && continue
    sed -i -e '/<Menuname>Android<\/Menuname>/d' \
        -e 's|^\([[:space:]]*\)<Menuname>Accessories</Menuname>|\1<Menuname>Android</Menuname>\n&|' "${menu}" &&
        grep -q '<Menuname>Android</Menuname>' "${menu}" && echo "   ${menu}: Android"
done
# Root's settings are a new user's: everything in /etc/skel, as it is now,
# over root's own files of the same names (.bashrc and .profile too). Then
# what root has besides, the same in both images: the file manager's keys
# and the package manager's window, and nothing of a session that ran while
# the image was made.
cp -a /etc/skel/. /root/ || exit 1
put root/.config/Thunar/accels.scm 644
put root/.config/synaptic/synaptic.conf 644
# Root does not need the Chromium profile, which takes 40 MB.
rm -rf /root/.config/chromium
rm -rf /root/.dbus/session-bus /root/.cache /root/.config/synaptic/lock /root/.config/synaptic/options
fc-cache -f >/dev/null 2>&1 || true

# 3. Pi-hole's unit, as its installer writes it where systemd is process 1.
say "Pi-hole"
if [ -f /etc/.pihole/advanced/Templates/pihole-FTL.systemd ]; then
    install -T -m 0644 /etc/.pihole/advanced/Templates/pihole-FTL.systemd "${UNITS}/pihole-FTL.service"
fi
# Pi-hole writes its queries to its database on the device's flash storage
# every minute and keeps 91 days of them: every 10 minutes and 30 days here.
if [ -x /usr/bin/pihole-FTL ]; then
    [ "$(pihole-FTL --config database.DBinterval 2>/dev/null)" = "600" ] ||
        pihole-FTL --config database.DBinterval 600 >/dev/null
    [ "$(pihole-FTL --config database.maxDBdays 2>/dev/null)" = "30" ] ||
        pihole-FTL --config database.maxDBdays 30 >/dev/null
fi

# 4. The services that start. A link to /dev/null in /etc/systemd/system
# masks a unit; the image masked the ones its init scripts started.
say "Units"
for unit in dbus avahi-daemon cron ssh shairport-sync unbound; do
    if [ "$(readlink "${UNITS}/${unit}.service" 2>/dev/null)" = "/dev/null" ]; then
        rm -f "${UNITS}/${unit}.service"
        echo "   unmasked ${unit}.service"
    fi
done
mkdir -p "${WANTS}"
rm -f "${WANTS}"/*
# shairport-sync, the AirPlay receiver, is one of them: its sound is played by
# Trixie.apk from PulseAudio (android-pulseaudio.service), so it needs no
# desktop session.
for unit in systemd-journald dbus avahi-daemon android-mdns cron ssh nqptp pihole-FTL shairport-sync android-systemd-dbus android-systemd-logind android-pulseaudio unbound xrdp-sesman xrdp; do
    for dir in "${UNITS}" /usr/lib/systemd/system; do
        if [ -f "${dir}/${unit}.service" ]; then
            ln -s "${dir}/${unit}.service" "${WANTS}/${unit}.service"
            continue 2
        fi
    done
    echo "   NO UNIT for ${unit}"
done
ls "${WANTS}" | tr '\n' ' '; echo
# OpenSSH's sshd-keygen.service makes missing host keys before ssh starts.
# initd does not know its ConditionFirstBoot=, so it ran at every start; the
# first start of an image makes the keys (etc/trixie/boot). A mask, as a
# package upgrade puts the unit's .wants links back.
ln -sfn /dev/null "${UNITS}/sshd-keygen.service"
echo "   masked sshd-keygen.service"

# 5. SysV. The packages are removed already; this takes their configuration.
say "SysV"
for pkg in initscripts sysv-rc sysvinit-core insserv orphan-sysvinit-scripts startpar; do
    case "$(dpkg-query -W -f '${db:Status-Abbrev}' "${pkg}" 2>/dev/null)" in
    rc*) dpkg --purge "${pkg}" >/dev/null 2>&1 && echo "   purged ${pkg}" || echo "   COULD NOT purge ${pkg}" ;;
    ii*) echo "   ${pkg} is installed: left" ;;
    esac
done
# Init scripts that belong to no package: the image's own, which the hooks
# and units replace.
for script in /etc/init.d/*; do
    [ -f "${script}" ] || continue
    if ! dpkg -S "${script}" >/dev/null 2>&1; then
        rm -f "${script}"
        echo "   removed ${script}"
    fi
done
# shairport-sync is started by its unit: nothing uses the package's init
# script.
rm -f /etc/init.d/shairport-sync
rm -f /etc/rc?.d/[SK]* /etc/inittab /etc/rc.local
rmdir /etc/rc?.d 2>/dev/null
# What kept the init scripts and systemd's commands in step.
rm -f /usr/local/sbin/sysv-systemd-sync /.systemctl /.pihole-FTL
# Masks of units that came from the init scripts now gone.
for mask in "${UNITS}"/*.service; do
    [ "$(readlink "${mask}" 2>/dev/null)" = "/dev/null" ] || continue
    name="$(basename "${mask}" .service)"
    [ -e "/usr/lib/systemd/system/${name}.service" ] && continue
    [ -e "/etc/init.d/${name}" ] || [ -e "/etc/init.d/${name}.sh" ] && continue
    case "${name}" in *@|systemd-*|dbus-org.*) continue ;; esac
    rm -f "${mask}"
    echo "   removed mask ${name}.service"
done

# 6. Documentation that is there already; etc/dpkg/dpkg.cfg.d/01-trixie-nodoc
# keeps it from coming back with a package.
say "Documentation"
find /usr/share/doc -depth \( -type f -o -type l \) ! -name copyright -delete 2>/dev/null
find /usr/share/doc -depth -type d -empty -delete 2>/dev/null
rm -rf /usr/share/man/* /usr/share/info/* /usr/share/help/* /usr/share/gtk-doc/*

# Samba's log folder, its package's own, which sysprep used to remove with
# the logs: smbd could not open its log.
if dpkg -s samba-common >/dev/null 2>&1 && [ ! -d /var/log/samba ]; then
    install -d -m 750 -o root -g adm /var/log/samba
    echo "   /var/log/samba"
fi

# 7. xrdp, and xorgxrdp with Trixie's changes: the packages
# trixie-xrdp-build made, shipped for each architecture (arm64/ and armhf/
# in FOLDER, usr/local/share/trixie/xrdp), installed as they are and held
# at their versions; nothing is built here. Then Trixie's libraries, built
# in the image from the source the app brings (/usr/local/src/trixie) with
# Debian's gcc; what only the builds need goes again. They need the network,
# and a container started once by the app that brings the scripts. A library
# the image has already is kept unless its source is newer.
say "xrdp"
xdir="${SRC}/$(dpkg --print-architecture)/usr/local/share/trixie/xrdp"
xrdpdeb=$(ls "${xdir}"/xrdp_*.deb 2>/dev/null | head -n 1)
xorgdeb=$(ls "${xdir}"/xorgxrdp_*.deb 2>/dev/null | head -n 1)
if [ -z "${xrdpdeb}" ] || [ -z "${xorgdeb}" ]; then
    echo "   ${xdir} lacks xrdp_*.deb or xorgxrdp_*.deb" >&2
    exit 1
fi
xrdpver=$(dpkg-deb -f "${xrdpdeb}" Version)
xorgver=$(dpkg-deb -f "${xorgdeb}" Version)
if [ "$(dpkg-query -W -f '${Version}' xrdp 2>/dev/null)" = "${xrdpver}" ] &&
   [ "$(dpkg-query -W -f '${Version}' xorgxrdp 2>/dev/null)" = "${xorgver}" ]; then
    echo "   xrdp ${xrdpver} and xorgxrdp ${xorgver} are installed"
else
    # apt reads a package file only by a path it may read as its sandbox
    # user, and only by a name that ends in .deb
    xtmp=$(mktemp -d /var/tmp/trixie-xrdp.XXXXXX) &&
        cp "${xrdpdeb}" "${xorgdeb}" "${xtmp}/" && chmod 755 "${xtmp}" && chmod 644 "${xtmp}"/*.deb || exit 1
    # Maintainer scripts must not start xrdp in a stopped container.
    rcd=
    [ ! -e /usr/sbin/policy-rc.d ] || { rcd="${xtmp}/policy-rc.d.saved"; cp -p /usr/sbin/policy-rc.d "${rcd}"; }
    printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d && chmod 755 /usr/sbin/policy-rc.d
    apt-get -q update &&
        apt-get install -y -q --allow-downgrades --no-install-recommends \
            -o Dpkg::Options::=--force-confold -o Dpkg::Options::=--force-confdef \
            "${xtmp}/${xrdpdeb##*/}" "${xtmp}/${xorgdeb##*/}"
    rc=$?
    if [ -n "${rcd}" ]; then mv -f "${rcd}" /usr/sbin/policy-rc.d; else rm -f /usr/sbin/policy-rc.d; fi
    rm -rf "${xtmp}"
    [ "${rc}" = 0 ] || { echo "xrdp and xorgxrdp could not be installed" >&2; exit 1; }
    echo "   installed xrdp ${xrdpver} and xorgxrdp ${xorgver}"
fi
# The package files are kept in the image, as trixie-scrcpy's is, and only
# these two: the image holds every file of FOLDER.
mkdir -p /usr/local/share/trixie/xrdp || exit 1
for f in /usr/local/share/trixie/xrdp/*.deb; do
    [ -e "${f}" ] || continue
    [ "${f##*/}" = "${xrdpdeb##*/}" ] || [ "${f##*/}" = "${xorgdeb##*/}" ] || rm -f "${f}"
done
for f in "${xrdpdeb}" "${xorgdeb}"; do
    dst="/usr/local/share/trixie/xrdp/${f##*/}"
    if ! cmp -s "${f}" "${dst}"; then
        cp "${f}" "${dst}.new" && chmod 644 "${dst}.new" && chown 0:0 "${dst}.new" && mv -f "${dst}.new" "${dst}" || exit 1
        echo "   ${dst}"
    fi
done
# held at these versions, as trixie-xrdp-build holds what it installs
cat > /etc/apt/preferences.d/trixie-xrdp.new <<PIN
# trixie-xrdp-build
# xrdp and xorgxrdp, the latter with Trixie.apk's changes to its drivers,
# made by trixie-xrdp-build and installed from the image's source
# (contrib/image/tools/to-initd.sh). Run trixie-xrdp-build for newer versions.
Package: xorgxrdp
Pin: version ${xorgver}
Pin-Priority: 1001

Package: xrdp
Pin: version ${xrdpver}
Pin-Priority: 1001
PIN
mv -f /etc/apt/preferences.d/trixie-xrdp.new /etc/apt/preferences.d/trixie-xrdp
apt-mark manual xrdp xorgxrdp >/dev/null

# SDL3, which Android apps' windows (trixie-scrcpy) are drawn with: a newer
# one than trixie's, which loses track of a maximized window under Xfce (a
# window that opened maximized could no longer be dragged off the top). The
# package contrib/sdl3/build.sh made, shipped for each architecture as
# xrdp's are (usr/local/share/trixie/sdl3), installed as it is and held at
# its version.
say "SDL"
sdir="${SRC}/$(dpkg --print-architecture)/usr/local/share/trixie/sdl3"
sdldeb=$(ls "${sdir}"/libsdl3-0_*.deb 2>/dev/null | head -n 1)
if [ -z "${sdldeb}" ]; then
    echo "   ${sdir} lacks libsdl3-0_*.deb" >&2
    exit 1
fi
sdlver=$(dpkg-deb -f "${sdldeb}" Version)
if [ "$(dpkg-query -W -f '${Version}' libsdl3-0 2>/dev/null)" = "${sdlver}" ]; then
    echo "   libsdl3-0 ${sdlver} is installed"
else
    stmp=$(mktemp -d /var/tmp/trixie-sdl3.XXXXXX) &&
        cp "${sdldeb}" "${stmp}/" && chmod 755 "${stmp}" && chmod 644 "${stmp}"/*.deb || exit 1
    apt-get -q update &&
        apt-get install -y -q --allow-downgrades --no-install-recommends \
            -o Dpkg::Options::=--force-confold -o Dpkg::Options::=--force-confdef \
            "${stmp}/${sdldeb##*/}"
    rc=$?
    rm -rf "${stmp}"
    [ "${rc}" = 0 ] || { echo "libsdl3-0 could not be installed" >&2; exit 1; }
    echo "   installed libsdl3-0 ${sdlver}"
fi
mkdir -p /usr/local/share/trixie/sdl3 || exit 1
for f in /usr/local/share/trixie/sdl3/*.deb; do
    [ -e "${f}" ] || continue
    [ "${f##*/}" = "${sdldeb##*/}" ] || rm -f "${f}"
done
dst="/usr/local/share/trixie/sdl3/${sdldeb##*/}"
if ! cmp -s "${sdldeb}" "${dst}"; then
    cp "${sdldeb}" "${dst}.new" && chmod 644 "${dst}.new" && chown 0:0 "${dst}.new" && mv -f "${dst}.new" "${dst}" || exit 1
    echo "   ${dst}"
fi
cat > /etc/apt/preferences.d/trixie-sdl3.new <<PIN
# SDL3 newer than trixie's, made by contrib/sdl3/build.sh in Trixie.apk's
# source and installed from the image's source
# (contrib/image/tools/to-initd.sh).
Package: libsdl3-0
Pin: version ${sdlver}
Pin-Priority: 1001
PIN
mv -f /etc/apt/preferences.d/trixie-sdl3.new /etc/apt/preferences.d/trixie-sdl3

say "Libraries"
if [ ! -x /usr/local/bin/trixie-lib-build ]; then
    echo "   trixie-lib-build is missing: start the container once with the app, then run this again"
    status=1
else
    names=
    case "$(dpkg --print-architecture)" in
    arm64) all="dialogs settings statx pidfd random lock memfd" ;;
    *) all="dialogs settings statx pidfd uname random lock memfd time64" ;;
    esac
    # The app puts its prebuilt libraries in at each start (init_libs in its
    # init component), each with trixie-NAME.built beside its sources, the
    # SHA-256 of the ones it was built from. A library is built here only
    # when the image lacks it or it was not built from the sources the app
    # brings now: where the app had no prebuilt one of them.
    for name in ${all}; do
        lib="/usr/local/lib/libtrixie-${name}.so"
        src="/usr/local/src/trixie/trixie-${name}"
        want=$(cat "${src}.c" "${src}.needs" "${src}.gives" 2>/dev/null | sha256sum | cut -d' ' -f1)
        if [ ! -f "${lib}" ] || [ "$(cat "${src}.built" 2>/dev/null)" != "${want}" ]; then
            names="${names} ${name}"
        fi
    done
    if [ -z "${names}" ]; then
        echo "   the image has the libraries, built from the sources the app brings"
    elif /usr/local/bin/trixie-lib-build ${names} >/var/tmp/trixie-lib-build.log 2>&1; then
        echo "   built and installed${names}"
        rm -f /var/tmp/trixie-lib-build.log
    else
        echo "   trixie-lib-build failed: see /var/tmp/trixie-lib-build.log"
        status=1
    fi
fi

# GPU drivers, so a device draws with its own GPU from the first start
# (core/gpu and core/virgl pick the path at each start): Turnip, Mesa's
# Vulkan driver for Adreno 6xx/7xx with the stock kernel's KGSL, and Mesa's
# virtio Vulkan driver for Venus (trixie-turnip-build), and libhybris, which
# loads a phone's own OpenGL ES driver (trixie-hybris-build). Neither holds
# anything of a device's: one build serves every device of an architecture,
# so every image has both.
#
# Each comes prebuilt for the image's architecture (arm64/ or armhf/ in
# FOLDER, usr/local/share/trixie/gpu/NAME.tar.gz), with NAME.sha256, the
# SHA-256 of the build script that made it (see contrib/image/README.md). A
# prebuilt one is unpacked when it was made by the script the app brings now;
# where it was made by another, or is missing, the script builds the driver
# here, which takes long and needs the network. /usr/local/share/trixie/gpu
# keeps the SHA-256 of what is installed, so a second run changes nothing.
say "GPU drivers"
gpubuild() { # NAME STAMP DIR... (what the prebuilt archive replaces)
    name=$1
    script="/usr/local/bin/trixie-${name}-build"
    stamp=$2
    shift 2
    if [ ! -x "${script}" ]; then
        echo "   ${script##*/} is missing: start the container once with the app, then run this again"
        status=1
        return
    fi
    sum=$(sha256sum "${script}" | cut -d' ' -f1)
    pre="${SRC}/$(dpkg --print-architecture)/usr/local/share/trixie/gpu/${name}"
    have=/usr/local/share/trixie/gpu/${name}.sha256
    if [ -f "${stamp}" ] && [ "$(cat "${have}" 2>/dev/null)" = "${sum}" ]; then
        echo "   ${name}: the image has the build of this script"
    elif [ -f "${pre}.tar.gz" ] && [ "$(cat "${pre}.sha256" 2>/dev/null)" = "${sum}" ]; then
        for dir in "$@"; do
            rm -rf "/${dir}"
        done
        if tar -xzf "${pre}.tar.gz" -C / --no-same-owner; then
            mkdir -p /usr/local/share/trixie/gpu
            echo "${sum}" > "${have}"
            chmod 644 "${have}"
            echo "   ${name}: installed the prebuilt one"
        else
            echo "   ${name}: the prebuilt one did not unpack"
            status=1
        fi
    elif "${script}" >"/var/tmp/${script##*/}.log" 2>&1; then
        mkdir -p /usr/local/share/trixie/gpu
        echo "${sum}" > "${have}"
        chmod 644 "${have}"
        echo "   ${name}: built and installed (no prebuilt one of this script)"
        rm -f "/var/tmp/${script##*/}.log"
    else
        echo "   ${script##*/} failed: see /var/tmp/${script##*/}.log"
        status=1
    fi
}
case "$(dpkg --print-architecture)" in
arm64) triplet=aarch64-linux-gnu ;;
*) triplet=arm-linux-gnueabihf ;;
esac
gpubuild turnip "/usr/local/lib/${triplet}/trixie-turnip-build"
gpubuild hybris /usr/lib/hybris/trixie-hybris-build usr/lib/hybris

# 8. Files of packages that the image replaces. An upgrade of the package
# would put its own file back, so each is the image's in a way dpkg knows.
say "Package files"
# A diverted file stays: dpkg unpacks the package's copy beside it, as
# NAME.distrib. (/usr/bin/systemctl is diverted by the trixie-init package.)
# deb-systemd-helper goes on when "systemctl preset" fails, and Adwaita's
# cursors come from the image's icon theme.
for file in /usr/bin/deb-systemd-helper \
            /usr/share/icons/Adwaita/cursor.theme; do
    [ -n "$(dpkg-divert --list "${file}")" ] && continue
    dpkg-divert --local --no-rename --divert "${file}.distrib" --add "${file}" >/dev/null &&
        echo "   diverted ${file}"
done
# systemd-sysusers is systemd's own, which works in the container: the
# images had opensysusers, a shell version, diverted over it (with no copy
# of systemd's beside it), and /.systemd-sysusers, which the boot hook put
# back at every start.
if [ -n "$(dpkg-divert --list /usr/bin/systemd-sysusers)" ]; then
    rm -f /usr/bin/systemd-sysusers
    dpkg-divert --local --rename --remove /usr/bin/systemd-sysusers >/dev/null &&
        echo "   took the diversion of /usr/bin/systemd-sysusers away"
fi
rm -f /.systemd-sysusers /usr/bin/systemd-sysusers.org
if [ ! -x /usr/bin/systemd-sysusers ]; then
    # systemd's own copy back in its place (needs the network).
    { apt-get -q update >/dev/null 2>&1; apt-get -y -q install --reinstall systemd >/dev/null 2>&1; } &&
        [ -x /usr/bin/systemd-sysusers ] && echo "   reinstalled systemd's systemd-sysusers" ||
        echo "   could not reinstall systemd: /usr/bin/systemd-sysusers is missing until its next upgrade"
fi
# The window theme is the Trixie.apk theme's too, in
# /usr/share/themes/Trixie.apk/xfwm4: flat title bars in the GTK theme's
# header bar grey, with square corners, square buttons and thin glyphs. trixie-scale makes
# each user a copy at the panel's height (Trixie.apk-scaled), and again when
# these files are newer than the copy. The images had it as
# /usr/local/share/themes/Default/xfwm4, under the name of xfwm4's own
# theme, and before that over the files of xfwm4's package.
if [ -d /usr/local/share/themes/Default ]; then
    rm -rf /usr/local/share/themes/Default
    rmdir /usr/local/share/themes 2>/dev/null
    echo "   removed the window theme in /usr/local/share/themes/Default"
fi
if dpkg -V xfwm4 2>/dev/null | grep -q ' /usr/share/themes/Default/xfwm4/'; then
    # xfwm4's own theme back in its place (needs the network).
    { apt-get -q update >/dev/null 2>&1; apt-get -y -q install --reinstall xfwm4 >/dev/null 2>&1; } &&
        echo "   reinstalled xfwm4's own theme" ||
        echo "   could not reinstall xfwm4: its theme files differ until its next upgrade"
fi
for file in "${SRC}"/usr/share/themes/Trixie.apk/xfwm4/*; do
    put "usr/share/themes/Trixie.apk/xfwm4/${file##*/}" 644
done
# Each user's window theme is Trixie.apk's, and a copy scaled under the old
# name goes: trixie-scale makes the new one at the next login, as its
# record of the screen it last scaled for goes too.
for home in /etc/skel /root /home/*; do
    xml="${home}/.config/xfce4/xfconf/xfce-perchannel-xml/xfwm4.xml"
    [ -f "${xml}" ] || continue
    if grep -q 'name="theme" type="string" value="Default\(-scaled\)\{0,1\}"' "${xml}"; then
        sed -i -e 's/\(name="theme" type="string" value="\)Default\(-scaled\)\{0,1\}"/\1Trixie.apk"/' "${xml}"
        rm -rf "${home}/.local/share/themes/Default-scaled"
        rm -f "${home}/.config/trixie/scale-inputs"
        echo "   ${xml}: window theme Trixie.apk"
    fi
done
# What is left: a file of a package that differs from the package's and is
# not a settings file, which the next upgrade of that package would replace.
# (synaptic is the image's own build, and no source has an upgrade for it.
# In a 32-bit container trixie-chromium-link changes Chromium's files, and
# does it again after an upgrade.)
changed="$(dpkg -V 2>/dev/null | awk '$1 != "missing" && $2 != "c" && $2 != "/usr/share/applications/synaptic.desktop"')"
[ ! -e /var/lib/trixie/chromium-link ] ||
    changed="$(echo "${changed}" | grep -v ' /usr/lib/chromium/\(chromium\|lib[^/]*\.so\)$')"
# trixie-chromium-menu does the same with Chromium's texts.
[ ! -x /usr/local/bin/trixie-chromium-menu ] ||
    changed="$(echo "${changed}" | grep -v ' /usr/lib/chromium/locales/[^/]*\.pak$')"
if [ -n "${changed}" ]; then
    echo "   A package upgrade would replace these changed files:"
    echo "${changed}" | sed -e 's/^/   /'
    status=1
fi

say "Done"
exit "${status:-0}"
