virglrenderer in Trixie.apk
===========================

Programs in the container draw OpenGL with the phone's GPU through virgl:
Mesa's `virpipe` driver in the container sends the drawing over a socket to
a renderer on the Android side, `virgl_test_server_android`, which draws it
with the phone's OpenGL ES (`app/src/main/assets/env/include/core/virgl`
starts and tests it). The same renderer gives the container Vulkan
through Venus: Mesa's virtio Vulkan driver in the container sends Vulkan
commands over that socket, and `virgl_render_server_android`, which the
renderer starts, runs them on the phone's own Vulkan driver. `build.sh`
builds the renderer from source:
virglrenderer 1.3.0 and libepoxy 1.5.10, for Android 5.0 (API 21) and
newer, for armeabi-v7a and arm64-v8a.

    contrib/virglrenderer/build.sh /path/to/android-ndk-r28c [work folder]

It downloads both, virglrenderer by the ID of its Git commit and libepoxy
checked against its SHA-256 sum, applies
`patches/`, builds with Meson and puts `virgl_test_server_android`,
`virgl_render_server_android`, `libvirglrenderer.so` and `libepoxy.so` in
`app/src/main/assets/bin/arm`
and `arm_64`, and the licences in `app/src/main/assets/env/licenses/virglrenderer`.
It needs Git, Meson, Ninja, pkg-config and Python 3 with `yaml` (installed into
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

Termux's other two patches, for Venus, are not used: they are for
Termux's own build of Venus, which this one does differently (`0015`,
`0016`).

`0011-pthread-barrier-before-android-7.patch` is Trixie.apk's:
`pthread_barrier_*` came with Android 7 (API 24), so below it Mesa's
code uses its own barrier, made of a mutex and a condition variable.

`0012-pbuffer-without-surfaceless-context.patch` is Trixie.apk's too:
virglrenderer draws without a window and asks the driver for
`EGL_KHR_surfaceless_context` and `EGL_KHR_create_context`, which many
OpenGL ES 3 drivers do not have (older Mali, Midgard's T6xx to T8xx among
them, and PowerVR). Without them, each thread that draws makes its
contexts current on a 1x1 pbuffer of its own (a surface is current in one
thread at a time), and contexts are made with their major version only,
which gives the driver's highest. Elsewhere nothing changes.

`0013-blit-fallback-when-gles-refuses.patch` is Trixie.apk's: some GLES
drivers refuse a `glBlitFramebuffer` that their rules allow (the
Mali-T720's, with an RGBX colour blit that glmark2's refract scene
makes). The renderer then marked the program's context broken and dropped
it; on GLES it now does such a blit with its shader blit instead, and logs
the first it had to.

`0014-plain-sysval-uniforms-with-12-blocks.patch` is Trixie.apk's, after
an idea in the unkernel project
(<https://github.com/pithings/unkernel/pull/74>): the renderer keeps one of
a stage's uniform blocks for its own values (VirglBlock: the clip planes,
the y flip and others). Where a GLES driver gives a stage only the 12
blocks OpenGL ES 3.0 asks for at least, as older Malis do, that left Mesa
11 beside its ordinary constants, and Mesa then turned uniform buffers off,
and OpenGL ES 3 with them. There, the renderer makes those values plain
uniforms and gives the program all 12 blocks.

`0015-venus-callback-calling-convention-on-arm32.patch` is Trixie.apk's:
32-bit Android's Vulkan calls its callbacks with the hard-float convention
(`VKAPI_PTR`), and Venus's debug callback lacked it, which the compiler
refuses for armeabi-v7a.

`0016-venus-host-visible-memory-as-ahardwarebuffer.patch` is Trixie.apk's:
memory the container's programs map (host-visible) is shared with them as
a dma_buf. Venus asks the phone's driver to export it as one, which Mali's
Android driver cannot do (it only imports), and its fallback is GBM, which
Android lacks; every such allocation failed. On Android the memory is now
an AHardwareBuffer (Android 8 and newer, `libnativewindow.so` loaded at
run time), imported into Vulkan as a dma_buf. It is uncached for the CPU
(`CPU_*_RARELY`): cached, the GPU's writes to Venus's fence feedback did
not reach the container, and waiting for the device failed.

`0017-venus-android-imports-mapped-memory-as-ahardwarebuffer.patch` is
Trixie.apk's: Qualcomm's Adreno drivers (the Adreno 619's on Android 14,
the 630's on Android 13) say host-visible memory can be exported as an
opaque fd, then fail every such export, and have no dma_buf import. Venus
believed them, its render server ended at a program's first mapped
allocation, and the program waited for ever. On Android the render server
now uses the AHardwareBuffer of `0016` for every driver, whatever it says
it can export: imported as a dma_buf where the driver has
`VK_EXT_external_memory_dma_buf` (Mali), and as an AHardwareBuffer
(`VK_ANDROID_external_memory_android_hardware_buffer`, which every Android
Vulkan driver has) where it does not (Adreno). The container still maps
the memory through the AHardwareBuffer's dma_buf.

Android
-------

Termux builds the renderer for Android 7; this build is for Android 5. It
draws with Adreno 619 on Android 14 (Nord N200), Mali-G57 on Android 11
(moto e20) and, with `0012`, Mali-T720 on Android 10 (Fire HD 8) and
Mali-T760 on Android 5.1 (an RK3288 box); Android 6 could not be tried.
The renderer needs a GPU driver with OpenGL ES 3: Trixie.apk tests it at
every start and keeps software rendering where it does not draw.

Venus needs a Vulkan 1.1 driver and Android 8 or newer (AHardwareBuffer).
On the moto e20's Mali-G57 (Android 11) vkmark scores 1338 without a
window. vkcube runs in a window on the desktop at about 90 frames a second
there, 80 on the Razer Phone 2's Adreno 630 and 28 on the Nord N200's
Adreno 619, whose images reach the screen through the CPU
(`MESA_VK_WSI_DEBUG=sw`: the desktop's X server has no DRI3). Zink, Mesa's
OpenGL on Vulkan, cannot run on it there: Mesa 26's Zink needs
`VK_EXT_robustness2`, which that driver lacks. Below Android 8, or without
Vulkan, the render server starts with each client and does nothing (about
400 kB); OpenGL is unchanged.

Each frame a program shows is read back from the GPU, and older Mali
drivers do that slowly: the Mali-T760's (r6p0) reads 21 MB a second
whichever way it is asked (glReadPixels from a texture, a renderbuffer or
a pbuffer, or through a pixel buffer object), so an 800x600 window costs
89 ms a frame however little it draws, and software rendering is faster
there for large windows. Newer drivers read far faster: the Mali-G57's
gives 71 in glmark2 through virgl against 53 in software.
