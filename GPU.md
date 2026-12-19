# GPU compatibility

Trixie gives Linux programs the device's GPU in one of four ways. The container picks the first one that works on the device each time it starts, or the one chosen in the app:

1. **Turnip**: Mesa's own Vulkan driver for Adreno GPUs, running in the container. Zink adds desktop OpenGL on top of it. It drives the Adreno 6xx, 7xx and 8xx; an older Adreno takes the next way.
2. **libhybris**: Android's own GLES driver loaded into the container. The desktop's programs draw OpenGL ES with it, and OpenGL up to 2.1 through gl4es, into their windows or off-screen.
3. **virgl**: Android's GLES driver runs in a renderer outside the container, and the container's Mesa sends it OpenGL. The **Venus** part of that renderer sends Vulkan the same way, on devices whose Android has a suitable Vulkan driver.
4. **Software**: llvmpipe on the CPU.

**GPU**, the first of the app's settings, chooses: Automatic (the order above, with what it takes on this device), Turnip, Hybris, VirGL or Software. It lists only the ones whose test passed on the device, which the container's first start finds out, and the first one after an update of the app, the drivers or Android; before that it has only Automatic and Software. A choice is used from the next start of the container on. Where its test no longer passes, the container takes the first that works, as with Automatic. `/etc/novirgl` in the container goes before the setting and keeps everything in software.

Every image has the drivers built for its architecture, so a device compiles nothing: install the app and it picks its way at the first start. `trixie-turnip-build` and `trixie-hybris-build` build them again by hand, and [contrib/image/README.md](contrib/image/README.md) says how the prebuilt ones are made.

`/run/gpu/mode` in the container names the first of Turnip and libhybris that passed its test, or what the setting chose (`turnip`, `hybris`, `virgl` or `software`); it is missing when neither did. Where the mode is `hybris`, the desktop session's programs draw with the phone's driver (see below), and a program started with `trixie-gles --mesa` uses virgl when `/run/virgl/ok` is there, and software when it isn't. Where there is no mode, the desktop uses virgl or software the same way. To see what the desktop uses:

- Device Info names the GPU, the driver in use and the kernel's modules for the GPU and the display, such as "Mali-G57 · Hybris · mali_kbase, sprd-drm-drv" or "Adreno 619 · Turnip · kgsl-3d, msm_drm"; so does the app's Status, under the processor's cores.
- The desktop session's `GALLIUM_DRIVER` is `zink` on Turnip and `virpipe` on virgl, and is not set in software; on libhybris the session also has `HYBRIS_EGLPLATFORM=x11`: `tr '\0' '\n' < /proc/$(pgrep -u "$USER" xfce4-session)/environ | grep -e GALLIUM -e HYBRIS_EGL`.
- In a desktop terminal, `glxinfo -B` shows the renderer, such as `GL4ES using Mali-G57` or `zink Vulkan 1.3(Turnip Adreno (TM) 619 (MESA_TURNIP))`.

To draw one program in software, for a comparison: `GALLIUM_DRIVER=llvmpipe PROGRAM` on virgl, and `env -u MESA_LOADER_DRIVER_OVERRIDE -u LIBGL_KOPPER_DRI2 LIBGL_ALWAYS_SOFTWARE=1 GALLIUM_DRIVER=llvmpipe PROGRAM` on Turnip, whose variables would keep Zink.

`/run/gpu/gles` holds the OpenGL ES version of the driver libhybris loaded, such as `3.2`. `/run/gpu/test.log` holds what each test said, and `/run/virgl/vulkaninfo` the result of the Vulkan test.

## Tested devices

| Device | SoC / GPU | Android | Container | Desktop OpenGL | Off-screen GLES (libhybris) | Vulkan |
|---|---|---|---|---|---|---|
| OnePlus Nord N200 | Snapdragon 480 / Adreno 619 | 14, kernel 5.4 | arm64 | **Zink on Turnip**, OpenGL 4.6 / ES 3.2 | not needed | **Turnip**; Venus too, with Android's Vulkan 1.1 |
| moto e20 | Unisoc T606 / Mali-G57 r28p0 | 11, kernel 4.14 | armhf | **libhybris**: OpenGL 2.1 / ES 3.2; virgl (ES 3.1) with `--mesa` | Mali-G57, ES 3.2 | **Venus**, Vulkan 1.1 |
| Fire HD 8 (douglas) | MT8163 / Mali-T720 r7p0 | 10 (LineageOS), kernel 3.18 | arm64 | **libhybris**: OpenGL 2.1 / ES 3.1; virgl (ES 3.0) with `--mesa` | Mali-T720, ES 3.1 | none (no Android Vulkan driver) |
| Rockchip RK3288 box | RK3288 / Mali-T760 r6p0 | 5.1, kernel 3.10 | armhf | **libhybris**: OpenGL 2.1 / ES 3.1; virgl (ES 3.1, slow, see below) with `--mesa` | Mali-T760, ES 3.1 | none (Android 5.1 has no Vulkan) |
| Razer Phone 2 | Snapdragon 845 / Adreno 630 | 13, kernel 4.9 | arm64 | **Zink on Turnip**, OpenGL 4.6 / ES 3.2 | not needed | **Turnip**, Vulkan 1.3; Venus too, with Android's Vulkan 1.1 |
| Fire 7 (austin) | MT8127 / Mali-450 MP4 | 7.1 (LineageOS 14.1), kernel 3.10 | armhf | **libhybris**: OpenGL 2.1 / ES 2.0; software (llvmpipe) with `--mesa`, as virgl needs OpenGL ES 3.0 | **Mali-450 MP**, OpenGL ES 2.0 | none (Utgard GPUs have no Vulkan) |
| Matricom G-Box Q3 Rel | Amlogic S905X / Mali-450 | 6.0.1, kernel 3.14 | armhf | **libhybris**: OpenGL 2.1 / ES 2.0; software (llvmpipe) with `--mesa`, as virgl needs OpenGL ES 3.0 | **Mali-450 MP**, OpenGL ES 2.0 | none (Utgard GPUs have no Vulkan) |
| Rabbit R1 | MT6765 / PowerVR GE8320 | 14 (LineageOS 21), kernel 4.19 | arm64 | **libhybris**: OpenGL 2.1 / ES 3.2; virgl with `--mesa` | PowerVR GE8320, ES 3.2 | **Venus**, Vulkan 1.1 |

### Speed

glmark2-es2 in an 800x600 window, four scenes (build, texture, shading=phong, jellyfish):

| Device | Path | Score | virgl | Software (llvmpipe) |
|---|---|---|---|---|
| moto e20 | libhybris | 223 | 80 | 72 |
| Razer Phone 2 | Zink on Turnip | 217 | 115 | 65 |
| OnePlus Nord N200 | Zink on Turnip | 133 to 172 | 81 | 75 |
| Fire HD 8 (douglas) | libhybris | 114 to 125 | 19 | 30 |
| Fire 7 (austin) | libhybris | 104 | – | 17 |
| Matricom G-Box Q3 Rel | libhybris | 68 to 86 | – | 25 |
| RK3288 box | libhybris | 52 | 7 | 20 |

The G-Box's kernel moves its GPU between 285 and 500 MHz by itself, so its results vary most from run to run.

Most of a frame's time goes into copying it to the window, not into drawing it: off-screen the same GPUs score two to five times as much.

On the RK3288 box glmark2's jellyfish scene through gl4es (`glmark2`, not `glmark2-es2`) ends with a segmentation fault; the other scenes run.

A whole five-minute YouTube video (AV1 and VP9, 24 frames a second), in full screen in Chromium. Video is decoded on the processor everywhere, and only where Chromium draws on the GPU is the rest of the work taken off it:

| Device | Chromium draws on | Video | Shown | Dropped |
|---|---|---|---|---|
| Razer Phone 2 | the GPU | 480p | 24 fps | 0.1% |
| OnePlus Nord N200 | the GPU | 720p | 24 fps | 0.2% |
| moto e20 | the GPU | 720p | 23.5 fps | 0.5% |
| Fire HD 8 (douglas) | the GPU | 480p | 23.4 fps | 1% |
| Fire 7 (austin) | the processor | 480p | 9.5 fps | 60% |
| RK3288 box, 1920x1080 | the GPU | 480p | 9 fps | 61% |
| Matricom G-Box Q3 Rel, 1920x1080 | the processor | 480p | 6.5 fps | 72% |

On the RK3288 box YouTube's automatic quality gave "Something went wrong"; choose 480p there.

vkmark, off-screen at 800x600:

| Device | Driver | Score |
|---|---|---|
| OnePlus Nord N200 | Turnip | 2394 |
| moto e20 | Venus | 1338 |

## Drawing with libhybris

Where `/run/gpu/mode` says `hybris`, the desktop session's programs draw with the phone's own driver: one that draws OpenGL ES through EGL uses it directly, and one that draws desktop OpenGL reaches it through gl4es. The session sets the variables for all of them (`/etc/xrdp/startwm.sh`), because the driver is several times as fast in a window as virgl or software:

| Full-screen glxgears | With the driver | virgl or software |
|---|---|---|
| moto e20, Mali-G57 | 148 to 160 fps | 52 to 58 (virgl) |
| Fire HD 8, Mali-T720 | 93 to 96 fps | 11 to 12 (virgl) |
| RK3288 box, Mali-T760, 1920x1080 | about 23 fps | 2 (virgl) |
| Fire 7, Mali-450 | 90 to 140 fps | 5 (software) |
| G-Box Q3, Mali-450, 1920x1080 | 31 to 82 fps | 2 (software) |
| Rabbit R1, PowerVR GE8320, 480x640 | 226 fps | 44 to 50 (virgl) |

A program gets OpenGL up to 2.1 this way. One that needs OpenGL 3 or newer is started with Mesa instead, on virgl or in software:

```sh
trixie-gles --mesa PROGRAM
```

Outside the desktop session, such as in an SSH shell with `DISPLAY` set, `trixie-gles` starts a program with the driver:

```sh
trixie-gles es2gears_x11
```

It sets libhybris's variables and starts the program; `trixie-gles --env` prints them as `export` lines:

```sh
LD_LIBRARY_PATH=/usr/lib/hybris LD_PRELOAD=/usr/lib/hybris/libtrixie-tlspad.so HYBRIS_EGLPLATFORM=x11 es2gears_x11
```

With gl4es its folder comes first in `LD_LIBRARY_PATH`, and `LD_PRELOAD` also has `libtrixie-hybris.so` ([contrib/hybris-log](contrib/hybris-log/README.md)): without it, as here, libhybris prints each Android library it looked for and did not find, most of which are no fault. It also sets `HYBRIS_LD_SHIM_LIBS` where the ROM has shim libraries. Where `/run/gpu/mode` does not say `hybris`, or `/etc/novirgl` is there, it starts the program unchanged and says so on stderr. `HYBRIS_EGLPLATFORM=x11` draws into a window; `HYBRIS_EGLPLATFORM=null trixie-gles PROGRAM` draws off-screen.

A program that draws desktop OpenGL gets the driver the same way, through [gl4es](https://github.com/ptitSeb/gl4es), which `trixie-hybris-build` builds into `/usr/lib/hybris/gl4es`:

```sh
trixie-gles glxgears
```

gl4es gives the program OpenGL up to 2.1 and GLX, and draws with the driver's OpenGL ES 2.0. `trixie-gles` puts its folder first in `LD_LIBRARY_PATH`, where it stands in for `libGL.so.1`, `libGLX.so.0` and `libOpenGL.so.0`.

| Test | Device | With `trixie-gles` | Without |
|---|---|---|---|
| glxgears, full screen | Fire 7, Mali-450 | 81 to 100 fps | 5 fps (software) |
| glxgears, full screen | G-Box Q3, Mali-450, 1920x1080 | 65 to 82 fps | 2 fps (software) |
| glxgears, full screen | moto e20, Mali-G57 | 130 to 139 fps | 74 to 81 fps (software) |
| glxgears, full screen | Fire HD 8, Mali-T720 | 84 to 89 fps | not measured |
| glmark2, ten scenes at 800x600 | Fire HD 8, Mali-T720 | score 83 | score 23 (software) |

gl4es refuses a context of OpenGL 3 or newer, so a program that can do without one carries on, and one that can't says so; start that one with `trixie-gles --mesa`. A full-screen `es2gears_x11` window runs at about 145 fps on the moto e20, where virgl gives 54, and at about 93 fps on the Fire 7, where software gives 5.

- The driver draws into buffers of Android's, and libhybris copies each frame into the window through shared memory. The X server's screen is plain memory that xrdp reads, and Android's buffers are in each vendor's own layout, so the server can't show one directly: a frame is copied twice, by libhybris and by the X server.
- A full-screen frame on the Fire HD 8 (1280x749) costs the driver 3.4 ms, libhybris's copy 3.9 ms and the X server's 4 ms. libhybris swaps red and blue as it copies, with NEON where the processor has it: without NEON the copy took 7.3 ms, and es2gears ran at 83 fps where it now runs at about 100. On the Fire 7 the X server is the limit (12.5 ms a frame), so it gains nothing there.
- The RK3288's driver gives only buffers the processor does not cache, whatever usage is asked for, and a full-screen frame at 1920x1080 took 46 to 63 ms to copy, where the same copy from ordinary memory takes 9. libhybris copies such a frame on four threads: full-screen es2gears runs at about 23 fps there, where it ran at 13.6. A window's first large frames are copied both ways, and again every 600 frames, and the threads are used only where they take less than three quarters of the time.
- On Android 8 and newer the buffers come from Android's allocator, through `libui_compat_layer.so` ([contrib/hybris-ui](contrib/hybris-ui/README.md)). On an older Android libhybris loads the device's gralloc module itself. A 32-bit container on a 64-bit Android gets the library's 32-bit build.
- The driver has OpenGL ES only: a program that uses GLX or desktop OpenGL reaches it through gl4es, up to OpenGL 2.1.
- GTK 4 programs draw with the driver on a Mali-G57. On a Mali-T720, a Mali-T760 and a Mali-450 GTK finds no OpenGL it can use and draws them on the processor, with Cairo.
- GTK 3 draws its programs on the processor everywhere. Its OpenGL widget (GtkGLArea) gets a context, so Xfce's About names the GPU, but a program whose shaders are written for OpenGL 3.2, as gtk3-demo's are, shows an empty widget, and gtk3-demo's crashed on the Mali-T760: start such a program with `trixie-gles --mesa`.
- A Mali-450 has no config with alpha and depth but no stencil, which some programs insist on (glmark2). libhybris lists each of its configs that has a stencil once more as one without.
- The copies cost more on a 1920x1080 screen: mpv's OpenGL output dropped most frames of a 720p video in a full window on the RK3288 box and the G-Box. `mpv --vo=xv` draws without OpenGL.
- A config with alpha is listed once for the screen's own visual and once for each 32-bit visual, as Mesa lists it, so a program that has already chosen its window's visual finds a config for it.

### Chromium

Where `/run/gpu/mode` says `hybris` and the driver has OpenGL ES 3.0 or newer (`/run/gpu/gles`), the `chromium` command draws pages and puts its window together on the phone's GPU. `etc/chromium.d/trixie-gpu` sets libhybris's variables and `--use-gl=angle --use-angle=gles-egl --ignore-gpu-blocklist --enable-gpu-rasterization --disable-gpu-sandbox`. `touch /etc/novirgl` puts Chromium back in software.

Against software, in a maximized window (fps, then the processor cores Chromium and the X server took together):

| Test | moto e20, Mali-G57 | In software | Fire HD 8, Mali-T720 | In software |
|---|---|---|---|---|
| WebGL, one full-window shader | 58 fps, 2.6 | 10.5 fps, 6.0 | 29 fps, 1.9 | did not draw |
| 40 moving translucent discs | 43 fps, 2.2 | 46 fps, 4.9 | 18 fps, 1.9 | 21 fps, 2.5 |
| Scrolling a Wikipedia article | 60 fps, 1.8 | 50 fps, 1.9 | 50 fps, 1.9 | 45 fps, 2.2 |
| 720p H.264 video, 30 fps, 30 seconds | 0 frames dropped, 1.6 | 1 dropped, 1.9 | 27 dropped, 2.2 | 304 dropped, 2.4 |

Video is decoded on the CPU either way.

- Chromium needs OpenGL ES 3.0 from the driver: ANGLE refuses a Mali-400/450 ("OpenGL ES 2.0 is not supportable"), so the Fire 7 and the G-Box stay in software: there `chromium` takes the session's libhybris variables out again.
- It was tried on the moto e20 (32-bit container, Android 11) and the Fire HD 8 (64-bit container, Android 10), for a few minutes a run. Older Adrenos, the RK3288 and long sessions were not tried.
- A program Chromium starts gets libhybris's variables too.

Venus also runs vkcube in a window on the desktop: 70 to 90 fps on the moto e20, 80 on the Razer Phone 2 and 53 on the N200 (28 before Mesa put the frame from shared memory, see below; the Razer Phone 2 has not been measured since). On the Adrenos, Vulkan lists Venus before Turnip, so a program that takes the first device it is given gets Venus.

## Limits

- **An Android driver that worked and stops working** is said in the log of the container's start ("hybris worked before and fails now"), as programs would only be slower. `contrib/device-check.sh`, run as root on the device, looks for what can cause it: folders mounted more than once or shared with Android's own mount namespaces, parts of Android's `/apex` missing where Trixie runs.
- **virgl needs OpenGL ES 3.0 on the Android side.** GPUs with OpenGL ES 2.0 only, such as the Mali-400 and Mali-450, can't run the renderer ("Unable to create GLES context >= 3.0"), so their desktop renders in software.
- **Mali desktops have OpenGL up to 2.1.** The session's programs draw with the phone's driver through libhybris and gl4es. A program that needs OpenGL 3 or newer is started with `trixie-gles --mesa`, and then draws with virgl or in software.
- **virgl on an Adreno 619 (OnePlus N200) has OpenGL up to 2.1 and is slower than software**: glxgears at about 30 fps, where software gives 50 and Turnip 70. Choose it there only to compare.
- **virgl on Midgard Malis (T7xx) is slower than software.** Every frame virgl shows is read back from the GPU. The T720's and T760's drivers read their tiled textures back at about 21 MB/s, so the desktop is faster on the CPU there.
- **Zink on Turnip shows its windows through a CPU copy.** The desktop's X server has no DRI3, so the session sets `LIBGL_KOPPER_DRI2=1` and `MESA_LOADER_DRIVER_OVERRIDE=zink` (Zink keeps its Vulkan swapchain, in GLX and in EGL; without it a window is drawn and stays black) and `MESA_VK_WSI_DEBUG=sw` (Turnip copies each frame into the window). A full-screen glxgears window runs at about 80 fps on the N200. Trixie.apk's Turnip and Venus have two patches for it (in `trixie-turnip-build`). Mesa reads the frame back through cached memory, where stock Mesa reads uncached memory. And it puts the frame into the window from a shared memory segment (MIT-SHM), where stock Mesa sends it through the X server's socket: the server reads a socket a buffer at a time, and the N200's kernel gives a socket 224 KB. Stock Mesa reaches 30 fps there, and 50 with the first patch alone.
- **Turnip lists the GPU for a program that enables `VK_KHR_display`**, as vkcube does with every driver that offers it. Stock Turnip on KGSL offers the extension and then lists no GPU for such a program; the third patch in `trixie-turnip-build` removes that, and the program finds the GPU and no display. vkcube runs at about 85 fps on Turnip on the N200.
- **Zink on Venus doesn't work on the Mali-G57.** Mesa's Zink needs `VK_EXT_robustness2` (nullDescriptor), and the G57's r28 driver lacks it. Newer Malis and Adrenos with it should get desktop OpenGL that way; this hasn't been tried.
- **32-bit containers on kernels older than 5.1** need `libtrixie-time64.so`, or Vulkan windows stay black. The container adds it by itself.
- **In a 32-bit container, libhybris's hooks use bionic's 32-bit `off_t` and `time_t`**, not the 64-bit ones trixie's armhf compiler gives by default. With 64-bit ones a Mali-400/450's driver maps no GPU memory and makes no context (EGL_BAD_ALLOC). `trixie-hybris-build` builds them so; a libhybris built before this needs building again.
- **On an Android before 8, libhybris gets Android's properties from the app.** There it doesn't read Android's property area: it reads `/system/build.prop` and the kernel's command line, which on many devices only root may read. Where the device names its gralloc module after `ro.hardware` (the G-Box's `gralloc.amlogic.so`), a desktop user's program loaded `gralloc.default.so`, and the driver refused its window's buffers (`eglMakeCurrent() failed`). core/gpu writes Android's `ro.` properties, without serial numbers, to `/run/gpu/android.prop` at each start, and `trixie-hybris-build`'s libhybris takes them over the other two.
- **LineageOS devices on Android 9 or older** may need a shim library that libhybris's older loaders don't read yet. Its Android 10+ loader reads the shim list.
