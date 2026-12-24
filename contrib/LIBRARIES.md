Shared libraries (.so) in Trixie.apk
====================================

Every `.so` file that Trixie.apk and its container images bring, what each
is for, and when it is loaded. "arm64" and "armhf" are the container's
architecture: the programs in it are all 64-bit or all 32-bit, whatever the
kernel is.

Not listed: the roughly 2,400 libraries of Debian's own packages, which are
unchanged, and Python's extension modules.

| Group | Runs in | Comes with |
| --- | --- | --- |
| [The desktop client](#the-desktop-client) | The app, on Android | The app |
| [The VirGL and Venus renderer](#the-virgl-and-venus-renderer) | A program on Android's side | The app |
| [For old kernels and 32-bit containers](#for-old-kernels-and-32-bit-containers) | Every program in the container | The app; two in the image |
| [For single programs](#for-single-programs) | The programs named | The app |
| [Drawing with the phone's own driver](#drawing-with-the-phones-own-driver) | Programs that draw, in Hybris mode | The image; two from the app |
| [Open GPU drivers](#open-gpu-drivers) | Programs that draw, in Turnip or VirGL mode | The image |
| [Display, touch and sound](#display-touch-and-sound) | The X server, PulseAudio, AirPlay | The image |
| [Libraries that are not ours](#libraries-that-are-not-ours) | Various | Android, Debian, Google |


The desktop client
------------------

In the APK under `lib/arm64-v8a` and `lib/armeabi-v7a`. All but
`libtrixie-fb.so` are loaded together, the first time the app uses its desktop
client.

| Library | Purpose | When it is used |
| --- | --- | --- |
| `libfreerdp-android.so` | Joins the app's Java code to FreeRDP | Whenever the desktop is opened |
| `libfreerdp-client3.so` | FreeRDP's client: channels such as clipboard and sound | With the one above |
| `libfreerdp3.so` | FreeRDP itself: the RDP protocol and its picture formats | With the one above |
| `libwinpr3.so` | The Windows functions FreeRDP is written with | With FreeRDP |
| `libss3.so`, `libcrypt3.so` | OpenSSL's `libssl` and `libcrypto`. Renamed, so that an old Android does not give FreeRDP its own libraries of those names | With FreeRDP |
| `libopenh264.so` | Cisco's H.264 decoder | Loaded with FreeRDP; decodes only where a session sends H.264 |
| `libcjson.so`, `liburiparser.so` | Read JSON and web addresses for WinPR | With WinPR |
| `libc++_shared.so` | The C++ library of Android's NDK | With native code that is written in C++ |
| `libtrixie-fb.so` | Shows the desktop's picture straight from memory shared with the container, past xrdp, which is much faster ([fb](fb/README.md)) | When the desktop is on the app's own screen. Without it the picture comes through RDP |


The VirGL and Venus renderer
----------------------------

In the APK under `assets/bin/arm` and `arm_64`
([virglrenderer](virglrenderer/README.md)).

| Library | Purpose | When it is used |
| --- | --- | --- |
| `libvirglrenderer.so` | Draws the OpenGL, and runs the Vulkan (Venus), that programs in the container send over a socket, with the phone's own drivers | While `virgl_test_server_android` runs: where GPU is VirGL, or Automatic found neither Turnip nor Hybris working, and during the start's test of it |
| `libepoxy.so` | Finds the phone's EGL and OpenGL ES functions for it | With the one above |


For old kernels and 32-bit containers
-------------------------------------

In the container's `/usr/local/lib`, and listed in its `/etc/ld.so.preload`, so
**every program** loads them. Each stands in for something the device's kernel
does not have. The app checks the kernel at each start and lists only those
that are needed (`init/deploy.sh`). A library that is not needed is still on
the disk, but is not loaded.

| Library | Container | Listed when the kernel is | Purpose |
| --- | --- | --- | --- |
| `libtrixie-shm.so` (image) | both | any | Gives programs System V shared memory on top of `/dev/shm`, so that Chromium and the X server share pictures. Where the kernel has that memory, it passes every call on |
| `libgetentropy_shim.so` (image) | armhf | any | A `getentropy()` that reads `/dev/urandom` where the kernel has no `getrandom()`, before 3.17 ([getentropy](getentropy/README.md)) |
| `libtrixie-uname.so` | armhf | any | Says the machine is `armv7l`, so programs that pick a binary by it, such as Nextcloud's `notify_push`, do not take a 64-bit one |
| `libtrixie-statx.so` | both | older than 5.8 | Adds the mount ID that forky's systemd needs; without it packages fail to install |
| `libtrixie-pidfd.so` | both | older than 5.3 | Gives systemd's logins process descriptors (pidfds), and before 4.5 the cgroup line it reads |
| `libtrixie-time64.so` | armhf | older than 5.1 | Makes a wait with no end work; without it Vulkan windows gave up before their first picture |
| `libtrixie-random.so` | both | older than 3.17 | Random numbers inside a sandbox; without it every SSH connection closed at once |
| `libtrixie-memfd.so` | both | older than 3.17 | Memory for forky's picture loader (glycin); without it no icon loads and Xfce ends as it starts |
| `libtrixie-lock.so` | both | older than 3.15 | The file lock systemd takes; without it upgrades of dbus and openssh-server fail |

### By kernel version, newest to oldest

Read it downwards: each row keeps what the rows above it need, and adds what
that older kernel also lacks. Names are without `libtrixie-`; "getentropy" is
`libgetentropy_shim.so`.

| Linux | What is missing from here down | statx | pidfd | time64 (armhf) | random | memfd | getentropy (armhf) | lock | Loaded, arm64 | Loaded, armhf |
| --- | --- | :-: | :-: | :-: | :-: | :-: | :-: | :-: | :-: | :-: |
| **7.x to 5.8** | Nothing | | | | | | ○ | | 1 | 3 |
| **5.7 to 5.3** | The mount ID in `statx()` (came in 5.8) | ● | | | | | ○ | | 2 | 4 |
| **5.2 to 5.1** | `pidfd_open()` (5.3) | ● | ● | | | | ○ | | 3 | 5 |
| **5.0 to 4.5** | `futex_time64` (5.1) | ● | ● | ● | | | ○ | | 3 | 6 |
| **4.4 to 3.17** | cgroup v2 (4.5), also covered by pidfd | ● | ● | ● | | | ○ | | 3 | 6 |
| **3.16 to 3.15** | `getrandom()` and `memfd_create()` (3.17) | ● | ● | ● | ● | ● | ● | | 5 | 8 |
| **3.14 to 3.10** | Open file description locks (3.15) | ● | ● | ● | ● | ● | ● | ● | 6 | 9 |

● needed, and loaded. ○ loaded, but the kernel does the work itself. Empty: not
loaded.

The counts at the right include the two libraries whose need does not follow the
kernel's version:

- `libtrixie-shm.so`, in every container: needed on any kernel built without
  System V shared memory, as Android's usually are, old or new.
- `libtrixie-uname.so`, in every armhf container: needed on any 64-bit kernel,
  old or new.

Two exceptions:

- Some of Android's kernels from 4.9 to 4.19 have `pidfd_open()` of their own,
  but not all that goes with it. `libtrixie-pidfd.so` is loaded there too, and
  fills in only that gap.
- The app goes by the version number alone. A library for something a maker has
  added to an older kernel is still loaded, and passes the calls on.

What the test devices had loaded on 2026-12-18:

| Device | Linux | Container | Loaded |
| --- | --- | --- | --- |
| OnePlus Nord N200 | 5.4 | arm64 | 2: shm, statx |
| moto e20 | 4.14 | armhf | 6: shm, getentropy, uname, statx, pidfd, time64 |
| Razer Phone 2 | 4.9 | arm64 | 3: shm, statx, pidfd |
| Fire HD 8 | 3.18 | arm64 | 3: shm, statx, pidfd |
| G-Box Q3 | 3.14 | armhf | 9: all of them |
| Fire 7 | 3.10 | armhf | 9: all of them |
| RK3288 box | 3.10 | armhf | 9: all of them |

No test device has a kernel newer than 5.4, so the first row comes from the
code, not from a device. Trixie needs nothing more from a kernel newer than
5.8, as far as is known.


For single programs
-------------------

Also in `/usr/local/lib` and brought by the app, but loaded only by the programs
named here.

| Library | Loaded by | When, and how | Purpose |
| --- | --- | --- | --- |
| `libtrixie-dialogs.so` | Every GTK 3 program of the desktop | As it starts (`GTK_MODULES`, set by `startwm.sh`) | Keeps a dialog from being seen until it is in its place, makes file dialogs, menus and the panel fit a finger, and shows a program in the panel as it starts |
| `libtrixie-settings.so` | Xfce's Settings window | As it opens (`LD_PRELOAD`, set by `/usr/local/bin/xfce4-settings-manager`) | Larger icons in two or three columns |
| `libtrixie-touch.so` | Chromium | As it starts (`LD_PRELOAD`, set by `/etc/chromium.d/trixie-touch`) | Keeps the mouse moves made up from a touch out of pages, has new menus drawn at once, hides tooltips, and keeps its window no wider than the screen |
| `libtrixie-clip.so` | `xrdp-chansrv`, which carries the clipboard | For the whole session (`LD_PRELOAD` in `sesman.ini`) | Answers every program that asks for the clipboard, one at a time, so that a paste is not lost |
| `libtrixie-h264.so` | The `xrdp` that serves other computers | As it starts (`LD_PRELOAD`, set by `trixie-xrdp`) | Its H.264 from the device's own encoder, through `trixie-h264` (contrib/h264), where the device has one that works |
| `libtrixie-hybris.so` | The session's programs, in Hybris mode | With `libtrixie-tlspad.so`, below | Leaves out libhybris's harmless "library not found" lines |

Their sources are in
`app/src/main/assets/env/include/init/files/common/usr/local/src/trixie`, each
with a full explanation at its top. `contrib/libs/build.sh` builds these and
those of the section above for the app, and `trixie-lib-build` in a container.


Drawing with the phone's own driver
-----------------------------------

Used only where the GPU mode is **Hybris**: a phone or box with a Mali, an older
Adreno, or another GPU that Turnip cannot drive. libhybris lets Debian's
programs load Android's own driver. The libraries are in every image, in
`/usr/lib/hybris` (built by `trixie-hybris-build`), and stay unused in the other
modes.

| Library | Purpose | When it is used |
| --- | --- | --- |
| `libtrixie-tlspad.so` | Keeps the places free where Android's driver and glibc would write over each other's data | First in every program that uses the driver (`LD_PRELOAD`) |
| `libEGL.so.1`, `libGLESv2.so.2`, `libGLESv1_CM.so.1` | Stand in for Debian's EGL and OpenGL ES, and call Android's driver | When a program draws with OpenGL ES |
| `gl4es/libGL.so.1` (also as `libGLX.so.0` and `libOpenGL.so.0`) | gl4es: OpenGL up to 2.1, made of OpenGL ES 2.0 | When a program draws with desktop OpenGL. Not by Chromium |
| `libhybris-common.so.1` | libhybris's core, which joins Android's C library to glibc | With any of the wrappers |
| `libhybris/linker/jb.so` (armhf only), `mm.so`, `n.so`, `o.so`, `q.so` | Android's own linker, one for each generation of Android | One of them, chosen by the device's Android version |
| `libhybris/eglplatform_x11.so` | Puts the pictures into windows of the desktop | In the desktop session |
| `libhybris/eglplatform_null.so` | Draws without a window | In the test of the driver at a start |
| `libhybris/eglplatform_fbdev.so`, `eglplatform_hwcomposer.so`, `libhybris-hwcomposerwindow.so.1` | Draw straight to the screen | Not used by Trixie; built along with libhybris |
| `libhybris-eglplatformcommon.so.1`, `libhybris-platformcommon.so.1` | What the platforms above share | With them |
| `libgralloc.so.1`, `libhardware.so.2`, `libui.so.1`, `libsync.so.2`, `libandroid-properties.so.1` | Reach Android's window buffers, hardware modules, fences and properties | As the driver needs them |
| `libui_compat_layer.so` (from the app) | An Android library that gets window buffers from Android 8 and newer ([hybris-ui](hybris-ui/README.md)) | On Android 8 and newer: the app copies it to `/usr/local/lib/hybris-android` at a start, and removes it on an older one |
| `libui_compat_layer32.so` (from the app) | The same, 32-bit | In its place, where a 64-bit Android runs a 32-bit container |


Open GPU drivers
----------------

In `/usr/local/lib/aarch64-linux-gnu` or `arm-linux-gnueabihf`, in every image.

| Library | Purpose | When it is used |
| --- | --- | --- |
| `libvulkan_freedreno.so` | Turnip, Mesa's open Vulkan driver for Snapdragon's Adreno. OpenGL runs on it through Debian's Zink | GPU mode **Turnip**, on an Adreno 6xx, 7xx or 8xx |
| `libvulkan_virtio.so` | Venus: sends Vulkan to the renderer on Android's side | GPU mode **VirGL**, on Android 8 and newer with a Vulkan 1.1 driver |

In the **Software** mode none of the GPU libraries here are used: Debian's Mesa
draws on the processor.


Display, touch and sound
------------------------

Built for the image, and loaded for as long as the program named runs.

| Library | Loaded by | Purpose |
| --- | --- | --- |
| `xrdpmouse_drv.so` | The X server | The desktop's mouse and touch screen, with Trixie's patch for smooth scrolling and two-finger pinches ([xorgxrdp](xorgxrdp/README.md)) |
| `xrdpkeyb_drv.so`, `xrdpdev_drv.so`, `libxorgxrdp.so` | The X server | xorgxrdp's keyboard, its screen, and what its drivers share, with Trixie's patch for faster H.264 frames. From the same build (`trixie-xrdp-build`) |
| `module-xrdp-sink.so`, `module-xrdp-source.so` | PulseAudio | Carry the desktop's sound to the RDP client, and its microphone back. There are two copies: PulseAudio's module folder, and `/var/lib/xrdp-pulseaudio-installer` |
| `libalac.so.0` | `shairport-sync` | Apple's lossless sound format, for AirPlay |


Libraries that are not ours
---------------------------

Trixie uses these, but they come from elsewhere.

| Library | From | When it is used |
| --- | --- | --- |
| `libGLES_mali.so`, `libGLESv2_adreno.so` and the like | The device's `/vendor` or `/system` | In Hybris mode by libhybris, and in VirGL mode by the renderer |
| The device's Vulkan driver | The device's `/vendor` | By the renderer, for Venus |
| `libnativewindow.so` | Android | By `libui_compat_layer.so` |
| The ROM's shim libraries, such as `libshim_liblog.so` | Some custom ROMs | In Hybris mode, where the ROM lists them for its driver |
| Chromium's `libEGL.so`, `libGLESv2.so` (ANGLE), `libvk_swiftshader.so` and others in `/usr/lib/chromium` | Debian's `chromium` | By Chromium |
| `libwidevinecdm.so` | Google; Chromium downloads it into the user's profile | For video with copy protection. Found on the arm64 test device, not on the armhf one |


How this list was made
----------------------

From the contents of the APK (commit e01931a), the sources in this repository,
and running devices. On two of them every library that no Debian package owns was
listed, and the libraries the main programs had loaded were read from
`/proc/PID/maps`. To list them again in a container, as root:

    find / -xdev \( -name '*.so' -o -name '*.so.[0-9]*' \) ! -type d | sort > /tmp/all
    cat /var/lib/dpkg/info/*.list | sort -u > /tmp/debian
    comm -23 /tmp/all /tmp/debian
