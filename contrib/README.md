Sources
=======

`build-all.sh` builds every program and library the app carries, from the
sources below, into the places the app's build takes them from; the
repository carries none of them:

    git submodule update --init
    contrib/build-all.sh /path/to/android-ndk-r28c [work folder]

It needs curl, ar, git, make, a C compiler, perl, bzip2, xz, patch, cmake, meson,
ninja, pkg-config, Python 3 and Go 1.24.3 or newer; FreeRDP is a git
submodule, contrib/freerdp/FreeRDP, which GitHub's "Download ZIP" leaves out. Trixie's libraries for
the container's programs take Debian 13's gcc-aarch64-linux-gnu and
gcc-arm-linux-gnueabihf; contrib/libs/build.sh says how to build them in a
container on another system.

BusyBox: https://busybox.net (built by contrib/busybox/build.sh)

curl: https://curl.se (built by contrib/curl/build.sh)

FreeRDP: https://github.com/FreeRDP/FreeRDP (built by contrib/freerdp/build.sh)

PRoot: https://github.com/desktopecho/PRoot

pkgdetails https://dev.openwrt.org/browser/packages/admin/debootstrap/files/pkgdetails.c

QEMU: https://packages.debian.org/stretch/qemu-user-static

mke2fs and e2fsck (e2fsprogs): https://e2fsprogs.sourceforge.net (built by contrib/e2fsprogs/build.sh)

device-check.sh, run as root on a device after an install or a restart,
looks for what a running Trixie should not have: a second container,
folders mounted more than once or shared with Android, parts of Android's /apex missing, a GPU
path other than the one chosen. It only reads.

libtrixie-uname.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-statx.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-settings.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-dialogs.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-pidfd.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-random.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-lock.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-memfd.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-time64.so: Trixie.apk's own, in the app, for armhf (built by contrib/libs/build.sh)
libtrixie-touch.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-hybris.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-clip.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-h264.so: Trixie.apk's own, in the app (built by contrib/libs/build.sh)
libtrixie-shm.so: Trixie.apk's own, in the image (built by contrib/shm/build.sh)
libgetentropy_shim.so: Trixie.apk's own, in the armhf image (built by contrib/getentropy/build.sh)
libtrixie-fb.so: Trixie.apk's own (built by contrib/fb/build.sh)
trixie-lan: Trixie.apk's own (built by contrib/lan/build.sh)
trixie-h264: Trixie.apk's own (built by contrib/h264/build.sh)
libui_compat_layer.so: Trixie.apk's own, for libhybris in the container (built by contrib/hybris-ui/build.sh)
trixie-scrcpy: Ika's scrcpy, https://github.com/DesktopECHO/ika (from https://github.com/Genymobile/scrcpy), with Trixie.apk's changes, in the image (built by contrib/scrcpy/build.sh)
gnome-resources: Resources, https://gitlab.gnome.org/GNOME/Incubator/resources (GPL-3.0-or-later), in the image (built by contrib/resources/build.sh)
whiskermenu-pi: a page for Pi-hole in the Whisker menu, from Phi, https://github.com/ziyagenc/phi (GPL-3.0), in the image (built by contrib/phi/build.sh)
xrdpmouse_drv.so, libxorgxrdp.so: xorgxrdp's drivers, https://github.com/neutrinolabs/xorgxrdp, with Trixie.apk's patch, in the image (built in the container by trixie-xrdp-build)

trixie-chromium-link: Trixie.apk's own, for a 32-bit container (built by tools/chromium-link/build.sh)
initd: https://github.com/EdwardLab/initd (built by tools/initd/build.sh with tools/initd/initd-trixie.patch), in trixie-init, the Debian package of the container's init system, which the app installs in the container (built by contrib/trixie-init/build.sh)

virglrenderer and libepoxy: https://gitlab.freedesktop.org/virgl/virglrenderer, https://github.com/anholt/libepoxy (built by contrib/virglrenderer/build.sh, with Termux's patches)
