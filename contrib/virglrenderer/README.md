virglrenderer in Trixie.apk
===========================

Programs in the container draw OpenGL with the phone's GPU through virgl:
Mesa's `virpipe` driver in the container sends the drawing over a socket to
a renderer on the Android side, `virgl_test_server_android`, which draws it
with the phone's OpenGL ES (`app/src/main/assets/env/include/core/virgl`
starts and tests it). `build.sh` builds the renderer from source:
virglrenderer 1.3.0 and libepoxy 1.5.10, for Android 5.0 (API 21) and
newer, for armeabi-v7a and arm64-v8a.

    contrib/virglrenderer/build.sh /path/to/android-ndk-r28c [work folder]

It downloads both, checks them against their SHA-256 sums, applies
`patches/`, builds with Meson and puts `virgl_test_server_android`,
`libvirglrenderer.so` and `libepoxy.so` in `app/src/main/assets/bin/arm`
and `arm_64`, and the licences in `app/src/main/assets/env/licenses/virglrenderer`.
It needs Meson, Ninja, pkg-config and Python 3 with `yaml` (installed into
the work folder when Python lacks it).

The patches
-----------

`0001` to `0010` are Termux's, from its package virglrenderer-android
(https://github.com/termux/termux-packages, `packages/virglrenderer-android`),
for the same versions. They name Termux's folder as `@TERMUX_PREFIX@`,
which `build.sh` replaces with the app's `files` folder:

- `0001` sets up EGL without GBM on Android, which has no GBM.
- `0002` turns off a compiler error about GNU `offsetof` extensions.
- `0003` lets libepoxy load ANGLE's libraries instead of the system's,
  for the server's `--angle-*` options.
- `0004` makes shared memory with Android's ashmem where `memfd_create` is
  missing.
- `0005` logs the EGL version, vendor and extensions at start.
- `0006` turns off dual-source blending on Android, which Adreno GPUs
  cannot do.
- `0007` makes the server always draw with EGL, without a window, and
  OpenGL ES; adds `--angle-gl`, `--angle-vulkan` and `--angle-null`; and
  takes the socket from `VTEST_RENDERER_SOCKET_NAME` when it is set.
- `0008` decompresses DXTn (S3TC) textures, which OpenGL ES drivers do
  not take, with code from gl4es (`COPYING-gl4es`).
- `0009` has Mesa's code treat Android as plain Linux.
- `0010` keeps `memfd_create` and `timespec_get` out, which Android 5 and 6
  do not have.

Termux's other two patches are for Venus, virglrenderer's Vulkan, which
this build leaves out: Venus needs Android 7's Vulkan, and the container
draws with OpenGL.

`0011-pthread-barrier-before-android-7.patch` is Trixie.apk's:
`pthread_barrier_*` came with Android 7 (API 24), so below it Mesa's
code uses its own barrier, made of a mutex and a condition variable.

Android
-------

Termux builds the renderer for Android 7; this build is for Android 5. It
draws with Adreno 619 on Android 14 (Nord N200) and Mali-G57 on Android 11
(moto e20); Android 5 and 6 could not be tried. The renderer needs a GPU
driver with OpenGL ES 3: Trixie.apk tests it at every start and keeps
software rendering where it does not draw.
