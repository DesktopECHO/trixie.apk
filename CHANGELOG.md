# Changelog

## [2.0] - 2026-12-11

### Added
- The device's name and address in the app's bar are bold.
- GPU, the first of App settings, chooses how Linux programs draw: Automatic, which names what it takes on the device, or one of Turnip, Hybris, VirGL and Software. It lists only those that work on the device, and is used the next time Trixie starts.
- Resources, GNOME's system monitor, is in the menu's System category as "Resource/Device Info", and among the favourites after Htop, where a user made before it gets it once (in Device Info's place): the programs and processes, and graphs of the processor with its temperature, the memory, the drives and the network. Debian does not package it, so `contrib/resources/build.sh` builds it for arm64 and armhf (gnome-resources 51.0), and apt brings libadwaita. It draws in software, as GTK 4's OpenGL shows nothing on the desktop, finds the processor's sensor on Android devices, and reads the memory on kernels before 3.14. Its sidebar opens with Device Info: what the foot of the desktop's Device Info says (`trixie-status --about`), in three groups: Hardware, System and Desktop. Its window opens once it has something to show and that is drawn, after the panel's spinner; it was black until then, for 1.5 seconds on an N200 and 5 on a Fire 7. Of the drives and network interfaces it shows the one with `/` and the one in use; Preferences, Devices pins others. An interface goes by its name and IP address, and an Android app's process by its whole name (com.desktopecho.trixie), of which the kernel keeps the last 15 letters; Android's processes have the Android icon, which tells them from the desktop's, and the list's text and icons are a little larger. The network comes after the memory. The charts cover five minutes and open full, with what the app sampled; the battery's two, its level and the power used, cover twelve hours, a sample a minute, and are yellow where it charged. The power's goes up to 15 W, and anything higher stays at its top. Every chart of a page names the value at its top, and the pages are wider, with half as much left empty beside them. Power Usage is what the device uses, plugged in too where its kernel measures the USB input (Qualcomm's do), and elsewhere, while plugged in, Charging Power or Battery Drain, what goes into or comes out of the battery, or N/A where nothing is measured. The Fire tablets' battery current is read from MediaTek's own gauge, in Status as well, where it was always 0 mA, and a OnePlus Nord N200's, in mA where most are in µA, is also understood while it charges; which way the current goes, whose sign differs between devices, is learnt while one runs on its battery, as with a charger that gives about what the device uses the battery takes and gives by turns, though it "charges" all the while (an N200's power was 13% too low); a gauge shows when a charger is too weak: the battery then counts as discharging, whatever the kernel says. Battery has the temperature, current, voltage and charging state, and where battery protection pauses and resumes charging, which its charts show as dim lines. It has no page for the GPU, nor a GPU column in its lists unless turned on, as Android's kernels say nothing of it there: Device Info names it and its driver. A device with no battery, or with the made-up one many TV boxes' kernels have, has no Battery.
- The menus a long press opens in GTK 4 programs, such as Resources, have larger names further apart, as GTK 3's have; a GTK 3 program that runs as root, such as Synaptic, has them too.
- Volume down held while the app starts turns automatic start off and asks which app is Android's home screen: the way out of a device whose home screen is the desktop. With Trixie.apk Launcher the button is held while the triceratops shows; held earlier, while Android itself starts, it brings up Android's safe mode on many devices.
- A program started from the menu or the panel shows at once that it is starting: a button with its icon under a turning ring, in the panel, until its own button takes its place there, for 30 seconds at most. On a Fire HD 8 that is up to five seconds in which nothing showed whether the tap was taken. QTerminal, Htop and Android apps have it too.
- The image has Xfce's notification server (xfce4-notifyd), so programs' notifications show on the desktop and reach Android's while the desktop is not in front. `to-initd.sh` was to install it, but took a package dpkg only knew by name for an installed one. What a notification says starts below the panel, which covered its first line.
- Linux programs draw with the device's own GPU where it can be reached. On an Adreno 6xx or 7xx (Snapdragon), the desktop session's OpenGL runs on Zink over Turnip, Mesa's Vulkan driver for Adreno, through the stock kernel's KGSL: an Adreno 619 gives OpenGL 4.6 and OpenGL ES 3.2, in the desktop and on its own (`eglinfo -B -p surfaceless`). The image builds Turnip from Mesa's source with `trixie-turnip-build`, which a container can also run itself; it adds only Turnip, and Debian's Mesa stays everything else.
- On a Mali, or an Adreno Turnip does not drive, libhybris loads the device's own OpenGL ES driver from Android's /vendor or /system: a Mali-G57 on Android 11 and a Mali-T760 on Android 5.1 give OpenGL ES 3.2 and 3.1 to programs started with `HYBRIS_EGLPLATFORM=null LD_LIBRARY_PATH=/usr/lib/hybris LD_PRELOAD=/usr/lib/hybris/libtrixie-tlspad.so`. `trixie-hybris-build` builds it from Droidian's libhybris, with Trixie's changes for a stock Android's libc and for LineageOS's shim libraries; one build serves every Android version of its architecture. It draws off the screen only, so the desktop session itself does not use it yet. Nothing of a device's driver is copied or downloaded: it is used where Android keeps it.
- A program started with libhybris's variables and `HYBRIS_EGLPLATFORM=x11` draws OpenGL ES with the phone's own driver into a window of the desktop: about 145 fps for a full-screen es2gears on a Mali-G57 (virgl: 54) and 93 on a Mali-450 (software: 5). libhybris no longer gives a driver glibc's thread key 0, where a Mali-450 lost its current context and crashed in its first eglSwapBuffers; the window's image follows its size and has X's order of red and blue; on Android 8 and newer the buffers come from Android's allocator through `libui_compat_layer.so` (contrib/hybris-ui), and core/gpu mounts Android 11's binder devices in the container for it. GPU.md says how to start a program so.
- libhybris swaps red and blue with NEON as it copies a frame into its window: a full-screen es2gears on a Fire HD 8 (Mali-T720) runs at about 100 fps where it ran at 83. GPU.md says what a frame costs and why the X server can't show the driver's buffer directly.
- A 32-bit container on a 64-bit Android gets the 32-bit `libui_compat_layer.so`: the app carries it as `libui_compat_layer32.so` beside its 64-bit one, and core/gpu installs the one of the container's word size. It got the 64-bit one, which a 32-bit libhybris cannot load.
- Windows drawn through Turnip or Venus are faster where the kernel gives sockets small buffers: Mesa puts each frame into the window from a shared memory segment, where it sent it through the X server's socket. On the OnePlus Nord N200 a full-screen glxgears on Zink runs at about 80 fps (50 before) and vkcube on Venus at 53 (28 before); the moto e20, whose kernel has 2 MB buffers, is unchanged.
- vkcube runs on Turnip, at about 85 fps on the N200: Trixie.apk's Turnip lists the Adreno for a program that enables VK_KHR_display, where it listed none. Both are patches in `trixie-turnip-build`, and the images' prebuilt Turnip and Venus have them.
- `trixie-gles` also starts programs that draw desktop OpenGL, up to 2.1, on the phone's own driver: `trixie-hybris-build` builds gl4es (MIT) into /usr/lib/hybris/gl4es, which turns their OpenGL and GLX into OpenGL ES 2.0. On a Fire 7 (Mali-450) glxgears runs at 81 to 100 fps where software gives 5, and on a Fire HD 8 (Mali-T720) glmark2 scores 83 where it scored 23.
- A desktop user's program draws with the device's own driver on an Android before 8 whose gralloc module is named after `ro.hardware`: on a Matricom G-Box Q3 (Android 6, Mali-450) `trixie-gles glxgears` runs at 65 to 82 fps, where `eglMakeCurrent` failed. libhybris read that property from the kernel's command line, which only root may read there, and loaded Android's generic gralloc module, whose buffers the driver refuses. core/gpu now writes Android's `ro.` properties, without serial numbers, to /run/gpu/android.prop, and `trixie-hybris-build`'s libhybris takes them from there.
- The desktop session draws with the phone's own driver wherever the container chose libhybris (`/run/gpu/mode` says `hybris`): `/etc/xrdp/startwm.sh` sets libhybris's and gl4es's variables for every program, where only Chromium and programs started with `trixie-gles` had them. A full-screen glxgears runs at about 150 fps on a moto e20 (virgl: 55), 95 on a Fire HD 8 (virgl: 11), 13 on an RK3288 box at 1920x1080 (virgl: 2), 90 or more on a Fire 7 and 45 on a G-Box Q3 (software: 5 and 2). Programs get OpenGL up to 2.1 this way; `trixie-gles --mesa PROGRAM` starts one that needs more on virgl or in software, and `trixie-gles --env` prints the variables. Device Info's GPU card says "Hybris · Mali-G57" there. For this, libhybris names the X11 platform among EGL's client extensions and no longer crashes in `eglTerminate` without a display (mpv), lists a Mali-450's configs once more without their stencil (glmark2), and lists its 32-bit configs also when a program first asks without a display; gl4es refuses a context of OpenGL 3 or newer, which GTK 4 took and then aborted on, and names for each visual whether it has OpenGL, so GTK 3 finds a config (Xfce's About named no GPU).
- `trixie-gles PROGRAM` starts an OpenGL ES program with libhybris's variables, so it draws with the phone's own driver; where libhybris is not in use it starts the program unchanged and says so.
- Chromium draws pages and its window on the phone's own GPU through libhybris where the driver has OpenGL ES 3.0 (`etc/chromium.d/trixie-gpu`, from core/gpu's new /run/gpu/gles): on a Mali-G57 WebGL runs at 58 fps where software gave 10.5, and on a Mali-T720 a 720p video drops 27 frames in 30 seconds where software dropped 304. libhybris lists a config with alpha once for each 32-bit visual, as Mesa does, since Chromium picks its window's visual first, and sends each frame to the X server at once, so a menu, which draws once, is not left empty. A Mali-400/450 stays in software.
- libhybris draws with a Mali-400/450 in a 32-bit container (Fire 7, Mali-450 MP, OpenGL ES 2.0): trixie-hybris-build builds its hooks with a 32-bit Android's 32-bit `off_t` and `time_t`, where trixie's armhf compiler gives 64-bit ones, which sent the driver's mmap() to mmap64() with its offset read from the wrong place, so it mapped no GPU memory and made no context (EGL_BAD_ALLOC). core/gpu tests libhybris with a probe trixie-hybris-build makes, which draws into a pbuffer where the driver has no surfaceless context, as eglinfo needs. Run trixie-hybris-build again to get both.
- The container's start picks the GPU path (`core/gpu`): Turnip where it answers, else libhybris where the device has a driver for it, else virgl or software as before. /etc/novirgl in the container turns it off.
- virgl draws on GPUs whose OpenGL ES 3 driver has no EGL_KHR_surfaceless_context or EGL_KHR_create_context, as older Malis (Midgard's T6xx to T8xx) and PowerVR have: the renderer makes its contexts current on a 1x1 pbuffer instead (`contrib/virglrenderer` patch 0012). Tried on a Mali-T720 (Android 10) and a Mali-T760 (Android 5.1), where virgl had not started before.
- virgl gives OpenGL ES 3.0 on GPUs whose driver has only the 12 uniform blocks a stage OpenGL ES 3 asks for at least, as older Malis have: the renderer's own values, which took one of them, are plain uniforms there (patch 0014), and where Mesa would stay at OpenGL ES 2 only because the driver cannot draw into the packed float format, which OpenGL ES 3 does not ask of it, core/virgl's test finds that and the session tells Mesa (/run/virgl/env). On a Mali-T720, OpenGL ES 2.0 became 3.0, and glmark2's refract scene runs at 12 frames a second, against 2 in software; on a Mali-T760 (Android 5.1), OpenGL ES 2.0 became 3.1.
- A program no longer loses virgl when the GPU's driver refuses a framebuffer blit that OpenGL ES allows: the renderer draws it instead (patch 0013). glmark2's refract scene had closed the program's connection on a Mali-T720.
- libhybris loads the vendor's driver on ROMs that inject shim libraries into Android's own (LineageOS for phones their maker no longer updates): core/gpu reads the ROM's list, from init's LD_SHIM_LIBS or from its linker, keeps it in /run/gpu/shims, and passes it to libhybris (HYBRIS_LD_SHIM_LIBS), in its test and in the desktop session. On a Fire 7 (LineageOS 14.1) the Mali-450's driver now loads, where Amazon's gralloc needed the ROM's libshim_liblog.so, though it makes no context; where the ROM has no shims, nothing is set.
- "Device Info" in the desktop's Whisker menu (`trixie-status`): the app's Status screen on the desktop, its cards laid out as the app lays them out, upright or on its side. Its figures are the app's: while the app runs it writes its last five minutes of samples to the container's /run/trixie, so the graphs are full when it opens, and while it is open the app adds the battery's protection every 5 seconds and "trixie status" every minute. Where the app is not running it samples the same files itself. `trixie-status --text` prints a line every 5 seconds in a terminal.
- Status names the memory's type in place of "Memory" ("LPDDR4X") where the device says it: an Android property that names it, as some makers set, or the device tree's ddr_device_type on a Qualcomm phone; elsewhere it stays "Memory". The battery's current is shown without a sign, which kernels give either way round; the state beside the level says which way it flows.
- Status names the processor in place of "Processor" ("Snapdragon 480", "MediaTek MT8163", "Unisoc T606/T612/T616") and its cores under it ("2× Kryo 4XX Gold + 6× Kryo 4XX Silver"), in the app and on the desktop. The chip comes from the first source that names it: Android's ro.soc.model, a MediaTek's or a Samsung's own property, the kernel's Hardware line, the SoC's machine, the board's platform or the device tree; a table gives the name it is sold under, else the maker and the code. The cores come from /proc/cpuinfo, as lscpu names them. The app writes Android's names for the chip to the container's /var/lib/trixie/soc as it starts it, so the container never asks Android for them; `trixie-status --cpu` prints the name and the cores.
- Device Info names the GPU, the driver in use and the kernel's modules for the GPU and the display, or the kernel's names for their drivers where they are built in: "Adreno 619 · Turnip · kgsl-3d, msm_drm", "Mali-G57 · Hybris · mali_kbase, sprd-drm-drv", "Adreno 619 · Software · msm_drm" where Mesa draws on the processor. The app's Status says the same under the processor's cores. There is no graph of the GPU: most devices' kernels do not say its load.
- Status's Network card names the device's address on its network ("Network · 10.73.0.75"), in the app and on the desktop.
- The desktop's Device Info ends with what Xfce's About says of the system, in two columns as About has them: the device, the processor, the GPU, the memory and the disk, then the system, whether it is 32- or 64-bit, the distributor where the desktop names one and the kernel, then Xfce's and GTK's versions and the windowing system. The app keeps Android's maker and model in /var/lib/trixie/soc with the chip's names, so the desktop names the device ("motorola moto e20") where the app is not running. It takes the place of the System card, which said the same. Device Info leaves out the state of the components and the list of mounted parts that "trixie status" gives.
- Chromium draws on the GPU where Turnip drives it, and in software everywhere else, virgl included: on an Adreno 619 a 1080p video took a third less of the processor and dropped no frames; through virgl, on a Mali-G57, it took 10 to 20% more than in software for the same video.
- Status shows core/gpu "in use" in green where Turnip or hybris was found, "not used" in grey where neither was. Why a way was not taken is in /run/gpu/test.log in the container.
- Vulkan through the device's GPU where Turnip does not drive it, through Venus: Mesa's virtio Vulkan driver in the container (built by `trixie-turnip-build` beside Turnip) sends Vulkan over virgl's socket, and the renderer runs it on Android's own Vulkan driver (Android 8 and newer). core/virgl tests it with `vulkaninfo` while the container starts, before the desktop does, and leaves what it found in /run/virgl (`vulkaninfo`, and `vulkan` where it works), which the desktop session only reads. On a moto e20 (Mali-G57, Android 11) vkmark scores 1338, and vkcube runs at 75 to 80 frames a second in a window on the desktop. core/virgl knows Venus's device by its name, as a driver with Vulkan 1.1 (an Adreno 630's on Android 13) gives no driver ID. The renderer shares the memory programs map as AHardwareBuffers, as Mali's driver cannot export it (`contrib/virglrenderer` patch 0016).
- The container's programs no longer inherit the timer slack Android gives an app in the background (40 ms on a moto e20, against the kernel's 50 µs): cli.sh sets its own back, and everything it starts has it. A timed wait could end that much late; Vulkan through the renderer, which waits on it for every frame, ran at a quarter of its rate (vkcube 22 frames a second, 78 now).
- In a 32-bit container on a kernel older than 5.1 (moto e20, Linux 4.14; a Mali-T760 box on Android 5.1, Linux 3.10), a wait with no end no longer fails at once: glibc, without the kernel's futex_time64, refused any deadline past 2038 with EOVERFLOW, and Mesa's Vulkan windows, which wait for their next image with one, gave up before their first picture and stayed black. `libtrixie-time64.so` (`contrib/time64`), listed in /etc/ld.so.preload on such a device, gives those waits the latest deadline the kernel takes.
- The buttons at the Whisker menu's foot (Xfce's settings, Restart, Power Off) work on a right click, which is a finger held still: nothing else sets them off. The earlier rules are gone, a hold of 0.6 seconds and the client acting on them at once, before the finger was lifted.
- While the Whisker menu is open, the grey bar covers the few pixels of the panel that showed past the menu's column of categories when no window's icon follows the menu button.
- The Android menu fills, and Android apps start from it, on Android 5, which has no env command: the scripts set Android's environment themselves.
- With Trixie.apk Launcher, the tricerasplash stays up from Android's start where the root manager gives no root until Android has started (SuperSU): the home screen asks again for a minute, and the app's screen shows a start begun behind it under the tricerasplash. The app's console showed in its place.
- The buttons at the Whisker menu's foot also take a mouse's left button held on them for half a second, as a finger held still: with a mouse only its right button set them off.
- A container set up by a version that asked for no host name starts: its configuration is given the device's name first, where the start ended at "Missing parameters: HOST_NAME".
- A window too large to maximize (Synaptic on an upright phone) opens with its top at the desktop's top, centred across, and is put back there when it is dragged to the top and let go, as another window is maximized there.
- Settings has one window: opened again, the one that is up comes to the front, where Settings started another.
- Settings' three buttons along its foot (Help, All Settings, Close) have a line around them, are a little smaller and stand a little way in from the window's edges. Its list has no scroll bar and keeps no room for one.
- An Android app's window has no Minimize button on a portrait screen, as the desktop's other windows have none there.
- Before Android 10, where an app cannot have a display of its own, the desktop's Android menu opens an app as Android's launcher does, on the device's screen, with no window on the desktop (it was a window that showed the device's screen).
- The desktop is at the right scale for another computer that connects through Remote Desktop, also where that computer's screen is as high as the device's is wide (1920x1080 or 2560x1440): it was taken for the device's own, and stayed twice as large on a device whose desktop is drawn at twice the size. It is looked at each time a client takes the session, not only when the screen's size changes.
- The desktop's menu button, and the panel with it, snaps into the screen's corner when it is let go near one: after a small move the panel could stand a few pixels below the top, with a black line over it. A newly installed image starts with both at the very top left.
- A window dragged on the desktop sticks to the screen's edges, the panel and other windows only right at them, not from a third of the panel's height away, where it jumped ahead of the finger and then waited for it.
- The home folder's link to Android's files, Redirect, is there from the desktop's first start, where a slow device had none.
- The desktop's menu is always at the left edge of the screen: on some devices it opened a little to the right the first time, with its right edge off the screen.
- Export no longer packs Android's own system files with the container, which made the backup twice as large on a device whose own GPU driver Trixie uses.
- The CPU graph in the desktop's panel is coloured as "Fire": green, and towards red the higher it goes.
- A stop of the container starts with an empty console, wherever it was asked for (the app's Stop, a restart, the notification, the desktop's power question): what it prints starts at the top, in the app and on the tricerasplash. The tricerasplash's console has a fifth of the space it had under its last line. As the container stops, the tricerasplash's console prints from its top down; as it starts, its lines stand on the bottom edge.
- The Whisker menu's first category and first row of programs are a little way under the panel. The grey bar beside the panel starts after the panel's icons of open windows, and does not cover them. The panel's menu button keeps its width when the client joins or leaves: Whisker made the button anew at the panel's own width, and the client's button then covered the first window's icon. The client's button over the panel's menu button has no highlight for focus or a pointer, which made it a lighter grey than the menu's categories. In the app, the address in the top bar is as large as the host name, and the button that confirms a stop or a restart is wide.
- The app's top bar says the state with a coloured dot alone, twice as large, without the word (which the menu's header still has): the host name with a capital first letter, cut short where the bar is too narrow, then the dot, then the address in larger text, all on one middle line.
- The app's Stop button, held, restarts the container: it asks with the same countdown as a stop, then stops the container and starts it again. The icon in the desktop's restart and power-off question is a quarter smaller.
- The app's top bar says the container's host name, in place of the profile's name, in larger text. The first profile is still called Debian.
- The panel's CPU meter is its first item, at the screen's edge, and the menu button after it ends on the line that divides the Whisker menu's categories from its programs: Trixie.apk's own button covers it exactly, in the same grey as the categories, and its icon is over the categories' icons. A panel that had the meter after the button is changed round once. The tricerasplash shows the console's lines at the foot of the screen, and its triceratops in the middle of the top third. The grey bar beside the panel no longer flickers behind the restart and power-off question.
- The question before a restart or a power-off cannot be covered, minimized or moved: its window is not the window manager's, raises itself twice a second and takes the pointer and the keyboard while it asks. Its icon is seven times as large, midway between the top of the screen and the line that counts down, its text is 30% larger, and its button keeps one width while the seconds count down. A Whisker menu held open on an empty desktop closes for the buttons at its own foot, so the question no longer comes up behind it, and it keeps those buttons after a close it refuses: they used to disappear, as Whisker hides them before it closes.
- Status: the graphs show the last five minutes, a value every 2 seconds, and are full when the screen opens: the app samples the processor, memory, network and storage all the while it runs (`StatsHistory`), with the root shell it has open anyway and nothing written to storage. A fourth graph shows how full the storage the container is on is. The graphs showed one minute before, from the moment the screen opened.
- Status, and Device Info in the desktop's menu, show the battery's level as a graph of the last 12 hours, a value a minute, green and yellow where it charged, with the two levels charging is kept between as lines across it, each to the middle of its digits; it was a bar of the level. Each graph has the time it covers on it: "5 min", and "12 hours" for the battery's, and the value at its top: 100%, or the network's highest of the five minutes. Each has the colour it has in Resources, on a dim ground of it: one colour each for the processor, the memory, the network, the storage and the battery in all three. The battery's card is across the top, and the four others are under it, all the same size, held either way. The app's drew the last two of its five minutes, and draws all five. The battery's figures are read once a minute, with the graph's value, in place of every 5 seconds. The GPU, the driver in use and the kernel's modules are across from core/gpu in the components' card, in place of under the processor's cores.
- Held upright, title bars have no minimize button, only the one that closes; a program's button in the panel minimizes its window. Turned on its side, the device shows the minimize button again.
- The Whisker menu opens at once when the last program's window is closed or minimized, where it could take from a second to twenty.
- The Whisker menu is never dismissed while no program is in the panel: a tap beside it, Escape and its own button leave it open, where it closed and opened again a moment later. A program started from it leaves the menu open until the program's window comes.
- While the Whisker menu is open, a grey bar in the panel's colour fills the rest of the top row, from the panel's end to the screen's edge: the window behind the menu is inactive then, and its title bar and buttons showed there in a darker grey.
- Taps in an Android app's window are no longer lost before Android 14: a finger on the desktop took Android's focus from the app's display, and the button under it let go of its press, the more often the longer the tap. While an Android app's window is in front, and no keyboard is open, the desktop's window takes no focus.
- The keyboard opens again after Android has lost track of it: the key bar came alone and went after three seconds, in every program, once the window's record said a keyboard was shown that was not (seen on Android 11). The keyboard is now asked for as well, and the record is put right when none comes.
- The Whisker menu has a restart and a power-off button at its foot, beside the one for Xfce's settings: they restart or power off the device. A question first fills the screen, 80% opaque, and counts 30 seconds down before it goes ahead; its button goes ahead at once, and a tap anywhere else cancels and goes back to the opened menu. The three buttons at the menu's foot stand a little apart and take a finger held on them, not a tap. The desktop closes at once, and the app stops the container, as its STOP button does, before Android goes down. `reboot` and `poweroff` in a terminal do the same.
- A program that is starting is not started twice: the menu stays open until the program has its window, and a second tap on it does nothing until then. After that it does what it always did, such as a new tab in Thunar.
- Windows dissolve into one another: a window opened, closed or minimized fades over the one before it instead of being drawn in pieces. A change between the programs in the panel, from the taskbar, has no dissolve: the new window is shown at once, whole. The dissolve otherwise takes 150 milliseconds, by the clock: a step that is slow to show makes the next a larger one, not the dissolve longer. Each step of the dissolve waits until the app has shown the last, so an old device shows fewer steps in the same time, and one too slow for a dissolve gets the new window at once.
- The tricerasplash: while the container starts and the desktop opens, the whole screen is black, with the blue triceratops in its top third and under it what the console says, in the console's font and colours. It is there from the tap on START (or, with Trixie Launcher as the home app, from the end of Android's boot) until one second after the desktop's client has its first picture; the app's own screen does not show in between. A tap on it over the app's screen shows the app.
- The Whisker menu stays open while no program's window is shown: closed with nothing else on the desktop, or when the last window closes or is minimized, it opens again. A program started from it is waited for, so the menu does not open over it. A minimized window brought back from the panel is in front at the first tap: the menu closes for it.
- The tricerasplash's console starts after the start's `core/net` line, and stays until the desktop's client opens over it: the triceratops alone is then shown until the desktop is there.
- Powering off or restarting from the Whisker menu shows the tricerasplash with the console as the container stops, service by service, until Android goes down.
- Whisker menu: half as much room again between a program's icon and its name.
- The desktop's wallpaper is black, with no picture. It is set once for each user, at the start of a desktop session, so a wallpaper chosen afterwards in Xfce's Desktop settings stays.

### Changed
- Trixie starts and stops much faster, as a start uses what the last one found out. On a OnePlus Nord N200 a start takes 6 seconds where it took 24, and the desktop is there after 8.5 instead of 27; on a Fire 7 it is 11 instead of 37, and 18 instead of 44. A stop takes 6 seconds where it took up to 21. Android's settings are made once for each time Android starts, the app's files are compared only when something changed, the test of VirGL and Vulkan is kept, Android is asked for its screen in the background, and the device's processes are searched once, not with a program or two for each.
- A start no longer waits for a network: without one it stood still until there was one. The clock is set as soon as there is.
- The console no longer shows neofetch's picture and figures at a start. What they said of the device is in Status and in the desktop's Device Info, which now have the screen's size and rate, how long the device has run (since when, on the desktop) and the processor's clock too.
- A stop asks the desktop's programs to end before it kills them, so Chromium closes as it should.
- The app's console no longer prints a line of 47 spaces in the banner of a stop, and the empty lines around its banners hold no space. The lines above and below "Container shutdown in progress" are long dashes, where they were underscores.
- Programs that draw through libhybris are faster where the driver's buffers are slow to read: on an RK3288 (Mali-T760) a full-screen es2gears at 1920x1080 runs at about 23 fps where it ran at 13.6. libhybris copies a frame to the window on four threads there.
- Over a window in full screen, such as a video, the triceratops that opens the menu is an outline, with no dark background around him. The open menu fills him in. He is one over every such window, also one opened after another was closed, where the new window got the old one's number and was not noticed, and also where the menu stayed open behind it.
- The image has Chromium 150 and keeps it there (`/etc/apt/preferences.d/trixie-chromium`), the last version that does not leave full screen by itself. It gets no security updates; `contrib/image/README.md` says how to have Debian's newest instead.
- Chromium in a 32-bit container starts in half the time: its window is there after about 20 seconds on a G-Box Q3, where it took 34, and its first page after 28 at most, where it took 65. Debian's 32-bit Chromium is a program and some 480 libraries, with 460,000 references by name between them, which the dynamic linker looked up at every start, passing 180 libraries on average for each. `trixie-chromium-link` (tools/chromium-link) does once, for each version of Chromium, what always has the same result: a library's references to what only it defines, and the order of the libraries. Loading the program takes 3 to 8 seconds on the RK3288, moto e20, Fire 7 and G-Box, where it took 15 to 21. It runs as the container starts and after each update of Chromium, for under a minute.
- The menu shows the host name, with a capital first letter, under its search box, where it showed the Android version. It follows **Host name** in Container setup from the next start, and a container installed before gets it with the app update.
- The tricerasplash (the triceratops over the console, at a start, as the desktop opens, at a power-off or restart) shows only with Trixie.apk Launcher ticked; without it the app's screen and the desktop show as they are.
- Chromium shows pages at 100% with its font size "Large" and its theme "Classic" (Settings, Appearance), for every user and however it is started; Chromium (Mobile) no longer zooms pages to 150%, which made a page laid out for a phone wider than the screen. Chromium's start script runs the new `trixie-chromium-defaults` (`/etc/chromium.d/trixie-defaults`), which sets the font size once in a profile where none was chosen and the theme once, and takes the page zoom back to 100% where it is still that 150%; a new profile has them from `/etc/chromium/master_preferences`, set at every start of the container. A zoom, font size or theme the user chooses later is kept.
- The Whisker menu opens right under the title bar, the panel's row, which stays in view with its buttons for the open windows, for minimizing and closing, and the menu's own button; the menu covered that row before, at the top of the screen. Its first category, Favorites, shows its own icon, where the app's menu button was drawn over it.
- In the Whisker menu a program's name is a little below its icon: 6 pixels are between them, where the name was against the icon. The rows of programs are 10 pixels further apart, so a name is clear of the icons of the row under it.
- An experiment, on unless Android's system property `debug.trixie.kbresize` is 0 as the desktop opens: the desktop ends at Android's keyboard. As the keyboard opens the desktop takes the size of the room above it, once, and as the keyboard closes the whole screen's again, once, with no size in between while the keyboard slides. Every window and the open menu then end above the keyboard by themselves, and the desktop is not told the room above the keyboard to fit the window in front there. The picture is not stretched while the size changes: its surface keeps the whole screen's size and a lower desktop is drawn at its top (`libtrixie-fb.so`), the first frame of a new size waits until the desktop has drawn itself again (`trixie-fb`), and the open menu takes the new height as the screen does (`libtrixie-dialogs.so`).
- Starting the container while it runs stops it first, then starts it. A second start on top of the first ended the first one's init but left its services running and started each of them again: services failed ("[FAIL] Start dbus", sshd's "Address already in use", two journal services) and the desktop did not come up. The start at boot leaves a container that Home has already started as it is.
- The Whisker menu and Android's keyboard: the menu opens with no keyboard; a tap in its search field opens the keyboard and the open menu shrinks above it where it is; dismissing the keyboard leaves the menu open, at its whole height again; and when the menu closes (something was started from it, or Back) the keyboard that opened for it closes too. The menu used to be closed and opened again for each new height, and closed whenever the keyboard was dismissed: a tap in the search field could lose the menu, and Home pressed while the keyboard was open (Android dismisses it at Home) opened the menu and closed it again, about one press in three. libtrixie-dialogs.so, in the menu's process, now resizes the open menu to the size trixie-text-focus writes on the root window (`_TRIXIE_MENU_SIZE`).
- Home, with Trixie.apk Launcher, always brings the Whisker menu on its Favorites, at once: open or closed, on another category or on search results, the menu shows its Favorites with an empty search field. Home's key (Super+Shift+Space) sent Print Screen where it meant Shift, so the desktop saw Super+Space: every second press closed the menu, and a press with the menu open typed a space into its search field. The key is now the panel's own (libtrixie-dialogs.so) and not a shortcut of the desktop's, whose grab took the open menu's focus and so closed it, and which started a program for each press. Before Android 12, Home left the screen black: Android stops a task from being moved to the front for five seconds after Home, so the desktop is now brought back by starting its own activity. Home that has to open the desktop first (no session was open) opens the menu too, once the session is there. Home also works while another menu is open (a window's menu, a program's): such a menu has the keyboard to itself, so Home's key is read as the X server's raw key events, the open menu is closed with Escape, and the Whisker menu comes.
- The Whisker menu's Power Off and Restart ask first (`trixie-power-ask`) for every user: a user whose buttons still ran `trixie-power` directly, which powered off or restarted without a question, gets the question at the next desktop session.
- After an update of the app, its operating environment (`cli.sh` and the container's scripts) is updated at once, and again before any start or stop if that did not happen, without the app's screen being opened: a device that starts from Trixie.apk Launcher or at boot no longer keeps the old version's scripts. The running container takes its new files at its next start.
- Powering off or restarting shows the console without its ">>> stop" line, and the tricerasplash shows a start's console without its closing "<<< start" line.
- The container's start from the app always opens the desktop: the "Desktop autostart" option is gone from App settings and from the install question.
- Automatic start is one option, the first of App settings, in place of the Autostart group's checkboxes and delay: its checkbox turns it on, and a tap on its name opens a window with what starts with Android and the startup delay. Server (no GUI), which is chosen at first, starts the container and opens no desktop; Desktop starts it with the desktop's session too (xrdp warmed up, no client), so the desktop opens at once; Trixie.apk Launcher (formerly Trixie Launcher) makes the desktop Android's home screen and opens it at boot. It is off until it is ticked; what was set before is kept. The delay is 0 seconds; the 30 that earlier versions kept as their default becomes 0 once, at the update. After an update the launcher is the home screen still: Android 7 asked which home app to use, as it forgets the default one while that is being replaced.
- The desktop opens without a jolt: its screen no longer slides in, and Android's own splash screen (the app's icon on a light screen) no longer flashes between the tricerasplash and the desktop.
- Android's status bar no longer comes down over the splash as the desktop connects: the desktop's session no longer has the phone's microphone record for a moment as it starts, which brought Android's green microphone mark, and the status bar with it.
- Android's navigation bar stays hidden while the desktop is on the screen, with Trixie Launcher as the home app too and with the keyboard up; a swipe from the screen's edge shows it for a moment.
- STOP in the app counts 30 seconds down before the container stops, in place of a yes or no: Stop now stops it at once, and a tap beside the question cancels.
- Trixie.apk is one of Android's home apps from its first start, so it can be picked in Android's own settings (Default apps, Home app), and Home then opens the desktop. The home app in use stays the default. Ticking Trixie Launcher in App settings also makes Trixie.apk the default home app; clearing it gives the default back to the home app it replaced.
- An Android app's window dragged to the left or right edge of the screen fills that half, as other windows do: the window manager moves it now.
- A maximized window dragged off the top by a finger gets the size the window manager gives it, the one it had before it was maximized, in place of a size of Trixie's own.
- Windows that fill the left and right halves of the screen keep their halves when the device is turned.
- A window whose program takes it out of being maximized as it opens is left as the program has it; Trixie no longer maximizes it again.
- Switching between a window with the keyboard and one without changes no window's size twice: a window is fitted above the keyboard once the keyboard has stopped, not while it is on its way.
- An Android app's window that opened maximized can always be dragged off the top: the image has SDL 3.4, built by `contrib/sdl3/build.sh`, in place of Debian's 3.2, which could lose track of a maximized window.
- A click or drag just after a touch lands where the finger is, not where the touch before it ended.

### Fixed
- The desktop opens after `apt-forky-upgrade` on devices with a kernel older than 3.17, such as the Fire 7's, where it closed about 12 seconds after it was opened: forky's GTK reads every picture, the icons too, through a kind of memory those kernels do not have, and Xfce's panel ended without its icons. `libtrixie-memfd.so` gives it files in `/dev/shm` instead.
- Updates of dbus and OpenSSH install on devices with a kernel older than 3.15 (a Fire 7, a G-Box Q3 and an RK3288 box), where apt stopped with "Failed to take /etc/passwd lock: Invalid argument" and left the package half configured: systemd asks for a kind of file lock those kernels do not have. `libtrixie-lock.so` takes the older kind for it.
- Trixie always has all of the processor. Started while the app was not on the screen, the whole container stayed in Android's "background" group on a device whose root tool leaves commands in the app's place, as the moto e20's does: four of its eight cores, and programs that draw in software at half their speed. `contrib/device-check.sh` reports a container in such a group.
- The app no longer stands still with grey buttons and a yellow light, and a restart that stopped Trixie now starts it again, on Android 6: Android's shell read for ever when a process ended as its name was read, and the app's time limit did not end that where Magisk gives root. One busybox grep reads the names now, and a root shell that does not answer in time is left for a new one.
- Full screen in Chromium on an Adreno: the "To exit full screen" box goes away after a few seconds, where it stayed on the video, and Chromium 151 and newer no longer leave full screen after 1.5 seconds about every second time.
- A window drawn through libhybris has its picture at its full size when the desktop maximizes it as its program starts: the picture could stay at the size the window was made with, in a corner (3 of 5 starts of es2gears on an RK3288). libhybris read the window's size before it asked the X server for changes of it.
- A program that draws OpenGL ES through EGL shows its picture in its window on an Adreno with Turnip, where the window stayed black: the desktop session names Zink as Mesa's driver (`MESA_LOADER_DRIVER_OVERRIDE=zink`), as LIBGL_KOPPER_DRI2 is only for programs that use GLX.
- The desktop no longer stays too low, with black above it and its lower part under the keyboard, when the keyboard closes and opens again quickly.
- Root can ping on devices with an older Android kernel (a Fire 7, Fire HD 8, G-Box Q3 and Razer Phone 2), where `ping` said "socket: Permission denied" unless it was started with sudo. Those kernels let a program open a socket only when it is in Android's group aid_inet or has the right to raw sockets, which ping puts aside as it starts. The app's root shell (`trixie shell`) and the container's services had none of root's groups; now they have them all, as a login gives them, and root is in Android's network groups before the first start's services run.
- The app no longer closes by itself when it comes back to the screen while a command writes to its console: the console's lines were read and added to at once.
- The app's bar, with the device's name and address, stays at the top of the app's screen on Android 11 and newer, where every start with Trixie.apk Launcher left it lower by the height of Android's status bar, over the console.
- Stopping and starting Trixie no longer restarts a device with an old kernel (a Fire HD 8's 3.18), and Android's folders no longer pile up in its mount list: what is mounted in the container stays there, where Android copied it to every app's and root shell's mount namespace.
- The device's own GPU driver still works after Trixie is stopped and started, where it could fail until the device was restarted and leave programs on slower drawing without a word: taking away the container's copy of Android's /apex also took the C library from under the original. A driver that worked and then fails is now said in the log of the start.
- An Android app's window closes as soon as its app is gone, on Android 10 too, where an app that crashed, was closed by Android or moved to another screen left its window open and empty. It also closes when the app never opened in it.
- The Whisker menu fills the screen when it opens just as the desktop changes size, as when a window is closed with Android's keyboard open, or the device turns: it stayed as high as the room above the keyboard, or as wide as the screen before, with black beside it. `trixie-screen-fit` sized an open menu only before it had set the new size, so a menu that opened in between got neither.
- A tap in an Android app's window is no longer lost when it is at a new place: the X server moves the mouse pointer to the finger, the window passed that on to the app, and Android cancels a finger's touch when a mouse moves during it.
- On Android 11, the first tap after an Android app's window came to the front is no longer lost: it brought in Android's navigation bar and did not reach the desktop, so the menu button did nothing until it was tapped again.
- A mouse click on Trixie.apk's menu button opens the Whisker menu and leaves it open: the click also reached the menu button of the desktop's panel right below it, so the menu opened and closed again (Android 6 and newer; a finger's tap always worked).
- The icons of open windows stay in the top row while the Whisker menu is open after the panel has started again: trixie-text-focus went on using the old panel's window, whose number the new panel can give to a small window inside it, and the grey bar beside the panel then covered the icons.
- The top row casts no shadow while the Whisker menu is open: the grey bar beside the panel, the menu's window and Trixie.apk's own button over the menu button each had one, which showed as dark edges on the panel and below it. The 10 pixels of room above the programs have their list's colour, where a strip in the menu's own colour looked like a shadow of the row.
- Desktop: a tap between two programs in the Whisker menu opens the nearer one. GTK took a tap only on an icon or on its name, so the room between the rows and the columns, and even that between an icon and its own name, did nothing. The programs' areas now meet halfway and end there, so the menu's empty room still opens nothing, and the menu looks as before.
- Home, with Trixie.apk Launcher, brings the desktop back on Android 12 and newer too when Trixie.apk's own screen was opened over it; the app's screen stayed in front.
- An Android app started from the menu with the keyboard open fills the desktop, as it does without the keyboard: its window is higher at its smallest than what the keyboard leaves free, so the window manager did not maximize it, and it stayed small after the keyboard went. So does any other program that is too high for the desktop above the keyboard.
- An update of the app replaces its files where root or another user had copied some in: it gives them back to the app first, asking for root only then. Before, the update stopped at the first file it could not replace and kept the old version's files from there on, on every later update too (a Fire 7 kept a week-old Device Status).
- The Whisker menu opens half a second after the desktop's client connects to a new session, not 30 seconds: the check that waits for the menu's size expected the whole work area's height, not the height under the panel that the menu is given, and ran into its time limit. The tricerasplash's triceratops is at one place on the screen in every stage of a start, whichever screen of the app shows it.

## [1.3.0] - 2026-12-09

### Added
- Android's apps in the desktop: the Android menu opens each app of the device in a window of its own, on an Android display made for the window that has its size and follows it, and the window sends the app the pointer and the keyboard. The menu follows the apps installed on Android, with their names and icons.
- A tap on the desktop shows a tiny drop of water where the finger landed: a bead with a ring spreading from it.



### Changed
- The app's main screen is laid out anew around the console, which is framed and marks `[OK]`, `[SKIP]`, `[FAIL]` and the lines that open and close a command in colour. One wide button below it is the action of the moment (Install until a container is installed, then Desktop) and one beside it starts or stops the container. The bar says whether the container runs, with the device's address.
- The app's menu ( ≡ ) is laid out anew: the app and what its container does at the top, App settings and Container setup under "Trixie", "Android settings" (new: it opens the device's own settings) under "Device", Install, Configure, Export and Status under "Maintenance", and About, with the app's version, and Exit at the bottom. It covers most of the screen and has two columns, three with the screen on its side. The menu at the bar's other end ( ⋮ ) is gone, and Clear with it.
- Status, in the menu, is a screen of its own: graphs of the last minute of the processor, the memory and the network, drawn anew every second, over what Status printed in the console, laid out as cards (the system, the components, the mounted parts). Battery protection, right under the graphs, is the level as a bar (blue below the level charging resumes at, green up to the level it pauses at, yellow above), whether charging is paused, and the temperature, current, voltage and power source, read again every 5 seconds.
- The dark theme has the colours of the desktop's own theme: the console and the menu are the colour of its windows and its Whisker menu.
- The web terminal is removed: its pages, its httpd service and its settings (it was off unless turned on in the app's settings file). The app's telnet service stays.
- "Updating operating environment" is a panel over the console that cannot be dismissed and appears in place, without animation, after the main screen; an update not done after 60 seconds is given up, with the error said.
- Container setup has **Host name**, above User name: the name the device and the container take at every start (without one, the device's name, as before). The app sets it; the container's own start script no longer does.
- Dialogs are rounded cards in the theme's colours, with the main button filled; checkboxes, switches and text fields are the app's blue. In App settings and Container setup the text starts at the screen's edge, with no empty strip before it.
- Export offers `/sdcard/Documents/trixie.tar.gz` (`trixie32.tar.gz` for 32-bit) as the archive, or `/data/local/tmp/` where root cannot write to Documents, and makes a missing folder.
- In the light theme the console's text is near black and the screen around the console is darker than it.
- The device's address on the main screen follows the network: it changes when the device joins another network and goes when it leaves one, instead of staying as it was when the screen opened. A Wi-Fi or Ethernet address is shown before a mobile network's.
- Battery protection keeps the battery between a minimum and a maximum charge while a charger is in (30% and 50% by default), instead of pausing charging at 60%. Its checkbox turns it on and off, and a tap on it sets both limits in one dialog. The minimum can be 10 to 95%, and the maximum at least 5% more, up to 100%, which meant off before: at 90% and 100% a full battery is not topped up until it is down to 90%. On a device without a battery, a TV box whose kernel makes up a test battery included, it is off and greyed out. It starts with the device, and keeps working when Android closes the app or the app is updated.
- Status shows whether battery protection is on and its limits.
- The Whisker menu fades in and out at the device's own pace, and opens sooner on an old device: about a quarter of a second sooner on a Fire 7 (2017). On that device it used to close a second after it was asked to.
- With Android's keyboard open, a window brought to the front takes the keyboard's room over from the window before it, instead of every maximized window getting its height back and losing it again. Where the keyboard closes, the desktop's picture no longer shows for a moment where the keyboard was.
- The app's own desktop client connects to a port of its own, open to the device alone (127.0.0.1:3390), without encryption: the picture never went through it, and the device did the work of TLS for its own keys and sound. Other computers connect to port 3389 as before, with TLS.
- Volume Control opens as high as its content, across the top of the desktop, instead of maximized.
- The Whisker menu is framed as the File Manager is: its categories start at the screen's edge, with a line between them and the programs.
- Thunar's status bar (the count of files and the free space) has its text at the right and the colour of the side pane.
- When the device turns, the screen fades to black and the desktop fades back in once it has settled at its new size: the wallpaper is drawn and the windows are in their new places, so nothing moves after it shows again. The cover used to go as soon as the desktop had its new size.
- An Android app's window keeps its picture as it was, unscaled, while it is resized, instead of a stretched and blurred one, and an app opens in its window without Android's opening animation.
- An Android app's window closes when Back at the app's first screen sends the app to the background.
- An Android app's window sticks to the desktop's edges as it is dragged near them, as other windows do, and its border has the colour of its title bar.
- One finger dragged in an Android app's window scrolls the app every time: the app also got a mouse click held where the finger went down, so most drags did nothing.
- A finger held still in Chromium opens its menu with Paste again, instead of a small Paste bubble that did not paste.
- A finger on the top bar of an Android app's window moves the window again, and takes a maximized one off the top.

### Fixed
- SSH logins work on devices with a kernel older than 3.17 (Android 5 and 6 boxes, older phones). OpenSSH 10 closed every connection before the key exchange there, as glibc could not get randomness inside sshd's sandbox without the kernel's `getrandom()`. `libtrixie-random.so` gives sshd and other programs `arc4random()` on those kernels only (`contrib/random`). A container made from an earlier image gets it with `sudo trixie-lib-build random` and a restart of the container.
- A container set up before this version also gets no scrollbars in programs and Chromium's pages, and the wide button for Xfce's settings in the Whisker menu: they came only with a new Debian image.
- Message dialogs, menus, drop-down lists, popovers and tooltips have square corners too, in GTK and Qt programs, like windows.
- A tap in the Whisker menu's search field opens the keyboard also when the menu was already open as the desktop came back (after the app was updated or Android closed it, or the menu the desktop opens with).
- A charger that stopped by itself is started again. Battery protection tries on a full battery how the device can pause charging, and the charger chip of a Razer Phone 2 then took nothing more from its charger, with every setting back at its own value: the battery ran down, 50% in 45 minutes. Its input is turned off and on when a charger is in, the device takes nothing from it and charging is not paused.
- Battery protection, stopped while charging was paused, could leave a shell running for ever on a whole processor (a Fire 7 stayed warm and drained): BusyBox's shell, in a script that had caught a signal, read nothing and never waited again. The shell is fixed, and a protection that does not stop is ended.
- Programs that have ended no longer stay behind as zombies on devices with an Android kernel from 4.9 to 4.19 (a moto e20, a Razer Phone 2): the desktop left one for every program it ran, over a hundred in twenty minutes. Those kernels have `pidfd_open()` without the `waitid()` that goes with it, which GLib relies on; `libtrixie-pidfd.so` now does that wait itself. A container made from an earlier image gets it with `sudo trixie-lib-build pidfd` and a restart of the container.

## [1.2.2] - 2026-12-07

### Added
- Battery protection, in the app's settings: charging pauses at a maximum charge (60% by default), so a device left on its charger is not held at 100%; a device already at 100% comes down to it. It works on most devices, MediaTek ones such as the Fire 7 included.
- Dragging a finger on the desktop scrolls what is under it, up and down or sideways, as on a phone, smoothly and with a flick that carries on. A drag that starts up or down stays up and down, and one that starts sideways stays sideways. Hold the finger still a moment to select text or drag; hold and lift to right-click. A small gray dot shows where the finger is.
- The desktop gets the room under Android's keyboard with gesture navigation (Android 12 and later), and "Hide navigation bar" keeps the navigation bar hidden, also with the keyboard open.

### Changed
- The desktop opens from a computer icon near the top left of the app's screen, and the app's menu is simpler: Profiles is gone, Settings is now App settings and Properties is Container setup. "Desktop autostart" in App settings decides whether the desktop opens when the container starts.
- File dialogs, Thunar and menus are easier to use with a finger: larger text, buttons and rows. Programs and Chromium's pages show no scrollbars, as a finger drags the view itself. Dialogs open with their title bar at the top, and the window in front stays above Android's keyboard.
- Chromium (Mobile) shows pages at 150%, and comes first in the menu's favourites.
- Qt programs such as QTerminal change scale with the rest of the desktop.
- Export suggests trixie32.tar.gz for a 32-bit Debian container and trixie.tar.gz for a 64-bit one, the names of the release's images.
- Status clears the console first, and ends with battery protection's state: the battery, the limit, the charging switch in use and whether charging is paused.

### Removed
- The Lock Home and Recents setting.

### Fixed
- Dragging windows works as expected again: to the top to maximize, to a side for half the screen, and down from maximized to a usable size.
- Android's status bar no longer stays over the desktop after a swipe from the top.

## [1.2.1] - 2026-12-04

### Added
- Display scale, in the app's settings: a dense screen can show a smaller desktop, enlarged, for less CPU.
- The desktop opens much sooner: a session is kept ready, and the Whisker menu is up in seconds.
- The desktop's toolbar is one button, the size of the panel: a tap opens the Whisker menu, a long press the keyboard, and a drag moves it. The panel follows the button.
- Xfce's Settings window has larger icons and text, and a window too large for the screen is fitted to it.
- Chromium's Memory Saver is on, leaving more memory to Android and the desktop.

### Changed
- The built-in desktop client takes the picture straight from the container: more frames a second for less CPU.
- The Whisker menu, dialogs and the keyboard's extra keys stay in place as the keyboard opens and the device turns, and a swipe from the top no longer pulls Android's notifications over the desktop.
- Windows have square corners, and the Whisker menu is opaque.
- A new container's password is also put on Android's clipboard, and new installs go in the app's `debian` folder.

### Fixed
- The journal, `apt-forky-upgrade` and logins work after the upgrade to forky on older kernels, such as the Fire HD 8's, and `nextcloudpi-install` no longer stops at redis-server on older ARM64 kernels.
- Opening the desktop while its session starts no longer makes a second, squashed session.

## [1.2.0] - 2026-11-25

### Added
- initd runs the container's services from systemd unit files: `systemctl`, `journalctl` and `loginctl` work as in Debian.
- Trixie.apk has its own Remote Desktop client, for Android 5.0 and newer, with OpenGL through the device's GPU (which Chromium uses too). The desktop follows the device as it turns, opens Android's keyboard for text fields, and scales itself for a computer that connects through RDP, with sound.
- `nextcloudpi-install` installs NextcloudPi.
- Trixie.apk keeps running in the background, for a device that serves around the clock.

### Changed
- Free fonts and one theme for GTK, Qt and the window manager, and Chromium comes with uBlock Origin Lite, which is in the image: it blocks from the first page of a new user's Chromium, without waiting for the Chrome Web Store, and keeps itself up to date from there.

### Fixed
- Trixie.apk runs on Android 5 and on kernels as old as Linux 3.10, and Chromium no longer crashes on 32-bit ARM devices.
- Pi-hole, MariaDB, Samba, AirPlay and NextcloudPi's services start reliably.
- The app is fully translated in all twelve languages.

## [2.6.0] - 2020-02-01
### Changed
- Set target version of SDK to 28 for binary execution in Android Q
- UI refactoring (@Iscle)
- Minimum Android API set to 21

## [2.5.1] - 2019-11-04
### Fixed
- Fixed Arch Linux package management

### Changed
- Changed a format for privileged users to UID:GID

## [2.5.0] - 2019-11-04
### Added
- Added compatibility with Android 10
- Added support for Docker images

### Fixed
- Fixed URL of Ubuntu repository
- Fixed Arch Linux deprecations

### Changed
- Updated built-in busybox to v1.31.1

### Removed
- Removed PRoot support
- Removed installing symlink to /system/bin

## [2.4.1] - 2019-10-20
### Added
- Added power trigger

## [2.4.0] - 2019-08-12
### Added
- Added support Alpine Linux
- Added support for Slackware x86_64
- Added built-in binaries for 64-bit architecture
- Added NET_TRIGGER in the properties dialog

### Changed
- Added executable permission for application directory
- Updated built-in busybox to v1.30.1

### Removed
- End of support for Gentoo

## [2.3.1] - 2019-07-29
### Added
- Added support Debian 10 (buster)

### Fixed
- Fixed problem with network trigger on Android 7+

## [2.3.0] - 2019-03-02
### Changed
- Code refactoring and migrated to AndroidX (issue #1058)

### Fixed
- Fixed start on boot on Android 8.1 (issue #1041)
- Fixed notification channels (issue #1059)
- Fixed Arch Linux bootstrap (issue #1055)

## [2.2.2] - 2018-11-25
### Changed
- Have separate source/target inputs for mounts (issue #1019)
- Replaced by dbus-run-session to dbus-launch

### Fixed
- Fixed problem with running "am" via unchroot (issue #987)
- Fixed problem with color in the list of mount points (issue #1018)

## [2.2.1] - 2018-10-29
### Changed
- Updated built-in busybox to v1.29.3

### Fixed
- Added package zstd for Arch Linux bootstrap

## [2.2.0] - 2018-08-25
### Changed
- All CLI files are moved to the environment directory
- Automatic start of httpd and telnetd after Android reboot
- Automatically change an interpreter in scripts after changing the environment directory
- Updated built-in busybox to v1.29.2
- Improved Arch Linux bootstrap
- The web terminal now opens in the Chrome custom tab (increases API to 15)

### Fixed
- Fixed problem with UID and GID numeration
- Fixed problem with lxpolkit (issue #978)
- Fixed problem with randomly disconnecting web terminal
- Access rules for web terminal by default "A:127.0.0.1 D:*"

## [2.1.1] - 2018-08-20
### Added
- Added support Fedora 28

### Changed
- Improved web terminal

### Removed
- End of support for Fedora 27 and below

### Fixed
- Fixed support Arch Linux i686 (http://mirror.archlinux32.org)
- Fixed problem with initial installation of Arch Linux (issue #986)
- Fixed CentOS bootstrap (issues #972)
- Fixed problem with NSS and systemd (issue #971)
- Fixed problem with unchroot am

## [2.1.0] - 2018-05-07
### Added
- Added support Ubuntu 18.04 LTS (bionic)

### Removed
- Disabled auto changing SELinux mode
- End of support for Android is below version 4.0

## [2.0.7] - 2018-04-25
### Changed
- Improved Gentoo bootstrap

### Fixed
- Fixed problem with seccomp (issue #869)

## [2.0.6] - 2018-02-17
### Added
- Added support for PulseAudio

### Changed
- Improved mount and unmount functions
- Force make a filesystem

## [2.0.5] - 2017-12-23
### Added
- Enabled journal for FS ext3/4, ext2 without journal
- Added an attempt to re-unmount in case of failure
- The e2fsck utility is included in the assembly
- START and STOP buttons in notification
- Show app after five taps on notification in stealth mode

### Fixed
- Fixed problem with running dbus in Fedora
- Fixed issue of creating a FS (mke2fs) when using busybox from system (issue #891)

## [2.0.4] - 2017-11-29
### Added
- Added support Fedora 26 and 27

### Changed
- Updated Arch Linux bootstrap

### Removed
- openSUSE end of support

## [2.0.3] - 2017-10-05
### Added
- Added GNU dd utility (issue #729)
- Added support for arm64 architecture in Gentoo
- Translated into Indonesian (issue #851)

### Fixed
- Fixed problem with set the variable name using the "config" command

## [2.0.2] - 2017-05-10
### Added
- Added file system check (issue #785)
- Added custom target type

### Changed
- Updated Arch Linux bootstrap (+libnghttp2, -xorg-utils)

### Fixed
- Fixed an architecture emulation via binfmt_misc
- Fixed issue of launching Xfce and Mate (issue #807)
- Fixed problem with showing menu button (issue #693)

## [2.0.1] - 2017-01-23
### Added
- Added Fedora 25 (issue #683)

### Changed
- Updated Arch Linux bootstrap (issue #699)

### Fixed
- Fixed Fedora and CentOS bootstrap (issue #646)

## [2.0.0] - 2016-08-17
### Added
- Added support Debian 9 (stretch), Fedora 24 and Ubuntu 16.10 (yakkety)
- Added support for work without root permissions (based on PRoot)
- Added interface for managing from TELNET (based on telnetd)
- Added web interface (based on httpd, websocket.sh and xterm.js)
- Added synchronization of the operating environment with server or other device
- Added function to generate a random password for user (instead changeme)
- Added function to track changes in the network and update the current container
- Added ability to add users to groups aid_ * from the application interface
- Added support for initialization systems run-parts and sysv
- Added an option to keep CPU running to do work while the screen is off
- Added an option to change the delay of start after opening XServer XSDL
- Added stealth mode
- Added ability to send notifications from a container through am
- Added MATE desktop environment
- Added autostart delay
- Created a repository of containers

### Changed
- The application interface is rewritten with Material Design
- Completed transition to the new CLI
- Extended syntax description of mount points, you can now specify to mount /from/dir:/to/dir
- Make an unified container profiles for CLI and the application interface
- Restore Android after closing Xorg session in framebuffer mode

### Removed
- Removed GNOME and KDE desktop environments

## [1.5.6] - 2016-02-16
### Added
- Added support kali-rolling in Kali Linux
- Added target type "Auto" for manual prepare target path
- Added timestamp support to log filename (${TIMESTAMP} variable)
- Added support /dev/net/tun (for OpenVPN)

### Changed
- Automatically switch to root (unchroot)
- Mount root with options "exec,suid,dev"

### Removed
- End of support Debian Squeeze and Kali Moto

### Fixed
- Fixed Arch Linux packages (close #529)

## [1.5.5] - 2015-12-26
### Added
- Added support CentOS
- Open a shell from Android Terminal Emulator
- Translated into Korean

## [1.5.4] - 2015-10-10
### Added
- Added support system BusyBox, a built-in is no longer supported
- Added option to display a time stamp
- Translated into Portuguese

### Changed
- Improved support for framebuffer

### Fixed
- Fixed a problem with user password that contains uppercase letters

## [1.5.3] - 2015-09-11
### Added
- Added an option to change the chroot directory
- Added unchroot script
- Implemented integration with Android
- Implemented integration with XServer XSDL
- Translated into Slovak and French
- Automatically select the language

## [1.5.2] - 2015-08-18
### Added
- Added support Slackware
- Added support Kali Linux 2.0 (sana)
- Added support tar.xz for RootFS installation
- Added support x86_64 (amd64) distributions
- Added export a container as rootfs archive (tgz or tbz2)
- Added ability to change password from GUI
- Added support aarch64 for Arch Linux
- Translated into Vietnamese

### Changed
- Modified update ENV mechanism
- Updated command line interface
- Updated root checker

### Fixed
- Fixed autostart problem

## [1.5.1] - 2015-05-20
### Added
- Added support for installation type in RAM
- Added fix for tty0 (use X options: "-sharevts vt0")
- Added handling for shutdown event
- Added support Ubuntu 15.10 (Wily Werewolf)
- Added support Fedora 22 (armhfp only)
- Added more locales
- Translated into German, Italian, Spanish and Chinese

### Changed
- Updated command "status"
- Updated security groups

## [1.5.0] - 2015-01-10
### Added
- Added support for devices with an Intel architecture
- Added support for cross-architecture installation x86 <-> ARM based on QEMU (binfmt_misc require support in the kernel)
- Added support Ubuntu 15.04 (Vivid Vervet)
- Added suits kali-dev and kali-rolling in Kali Linux
- Added support for third-party BusyBox (required /system/xbin/ash)
- Added support Ubuntu 14.10 (Utopic Unicorn)
- Added support arm64/aarch64 for some distributions

### Changed
- Updated built-in BusyBox to version 1.23.0 (builds with PIE and without PIE)
- Updated trixie shell

### Fixed
- Bugfix "Couldn't find these debs: 0"
- Fixed Gentoo installation problems

## [1.4.8] - 2014-12-09
### Added
- Added support Android 5 (PIE support)
- Added support Fedora 21 (armhfp only)

### Fixed
- Fixed LD_PRELOAD errors

## [1.4.7] - 2014-11-22
### Fixed
- Fixed packages list of Arch Linux (issue #161)
- Fixed error with VNC_ARGS (issue #153)

### Changed
- Added root to the group aid_inet be default (ticket #135)
- Updated openSUSE bootstrap (ticket #154)
- Save and restore SELinux state (ticket #167)

## [1.4.6] - 2014-06-22
### Added
- Added option to disable the built-in shell
- Added sync in framebuffer
- Added ACCESS_SUPERUSER permission

### Changed
- Operating environment by default: /data/data/com.desktopecho.trixie/linux

### Fixed
- Fixed packages list of Arch Linux (issue #136)
- Fixed packages list of openSUSE

## [1.4.5] - 2014-04-21
### Added
- Added support SELinux
- Added support Ubuntu 14.04 (Trusty Tahr)

### Changed
- BusyBox dynamically linked (fixed DNS resolver)

### Fixed
- Fixed X Window System startup
- Fixed dbus configuration

## [1.4.4] - 2014-01-16
### Added 
- Added support Fedora 20 (armhfp)
- Added VNC options

### Fixed
- Fixed broken packages in Arch Linux
- Bug fixes

## [1.4.3] - 2013-10-31
### Added
- Added support Ubuntu 13.10 (Saucy Salamander)
- Added three modes Android UI freeze
- Added autostart dbus in X-server mode and framebuffer
- Added an property "X options" for framebuffer

### Changed
- Change tightvnc to tigervnc in Arch Linux

### Fixed
- Fixed list of packages openSUSE installation

## [1.4.2] - 2013-09-11
### Added
- Added support Debian 8.0 (jessie)
- Added ability to choose components to install

### Changed
- Interface improvements

## [1.4.1] - 2013-06-26
### Added
- Added support for installation from rootfs archives (tgz, tbz2)
- Added custom installation type (install without make new image file and filesystem)

### Changed
- Improved mechanism of disk image file creation (fast re-creation)
- Improved framebuffer support

### Fixed
- Changing font size

## [1.4.0] - 2013-06-17
### Added
- Added function of import/export profiles
- Added support Fedora 19
- Added support Android 2.1 (API 7)

### Changed
- Updated list of packages for openSUSE (armv7hl)
- Improved command line utility trixie
- Automatic detection of screen resolution (for VNC)

## [1.3.9] - 2013-06-12
### Added
- Added support Gentoo (installation requires at least 4 GB of free space)

### Changed
- Limitation of scroll buffer size
- Automatic mount /dev/shm
- Updated debootstrap up to 1.0.48
- Support for multiple input devices in framebuffer mode (in xorg.conf changed lines are marked as #trixie)
- Hide icon in notification bar after you exit the application
- Solved problem with running SSH in Arch Linux
- Updated Arch Linux bootstrap

### Fixed
- Fixed conflict with SSH applications in Android

## [1.3.8]
### Added
- Added support Ubuntu 13.04 Raring Ringtail
- Added option for stop Android UI in framebuffer mode
- Added Wi-Fi lock
- Added support armv5tel architecture for openSUSE (VNC now works)

### Fixed
- Fixed problem with autostart

## [1.3.7]
### Added
- Added support Kali Linux
- Added ability to display GUI through framebuffer

### Fixed
- Fixed list of packages openSUSE installation
- Fixed pacman error "invalid option"

## [1.3.6]
### Added
- Added support Fedora 18
- Added application icon in notification bar

### Changed
- Updated openSUSE bootstrap
- Updated Arch Linux bootstrap

### Fixed
- Dbus error in Arch Linux and Fedora
- Wrong mount mode for /dev/pts

## [1.3.5]
### Added
- Added check superuser permissions (root)

### Changed
- Redesigned interface (include ActionBarSherlock)
- Improved autostart feature
- Automatic update operating environment
- Double tap for select profile

### Fixed
- Fixed incorrect use of default parameters

## [1.3.4]
### Added
- Added command status to trixie script
- Added function startup GNU/Linux when running Android (Settings -> Autostart)
- Added DPI property for VNC

### Changed
- Excluded lost package insserv form openSUSE installation
- Improved algorithm displaying reports

## [1.3.3]
### Added
- Added xorg-fonts-misc package in Arch Linux GUI installation

### Fixed
- Dbus error in Debian/Ubuntu
- Problem with update configuration file after change profile

## [1.3.2]
### Added
- Added support openSUSE installation

### Changed
- Improved Arch Linux mirrors settings
- Updated built-in BusyBox
- Configuration file is updated only when the parameters are updated
- Script trixie can now be run from Android console
- Now can create a symbolic link to trixie in /system/bin (Settings -> Create symlink)
- Notification of need to update the operating environment

### Fixed
- Wrong information size of image file in automatic calculation mode
- Crashes when VNC display not integer number

## [1.3.1]
### Added
- Added support Fedora installation

### Changed
- Improved Arch Linux locale support

## [1.3.0]
### Added
- Added support Arch Linux installation
- Added automatic calculation of image size (90% of free space, but not more than 4095 MB)
- Added subitem desktop environment "Other" (for manual settings)

### Changed
- Interface improvements

## [1.1.9]
### Added
- Added ability to select a desktop environment (TWM, LXDE, XFCE, GNOME, KDE)
- Added support for startup as root
- Added check for reserved usernames
- Added ability to change DNS server

## [1.1.8]
### Added
- Support mounting custom partitions from /dev (e.g. /dev/block/sda1)

### Changed
- Interface improvements

## [1.1.7]
### Added
- Support for architectures ARMv5TE and above
- Added feature mounting custom partitions
- Added feature to run multiple custom scripts

## [1.1.6]
### Added
- Added tracing mode
- Added feature save logs to file

### Fixed
- Fixed error of starting custom script

## [1.1.5]
### Changed
- Updated built-in BusyBox up to v1.21.0

### Fixed
- Fixed conflict with existing BusyBox

## [1.1.4]
### Changed
- Improved WiFi control
- Interface improvements

## [1.1.3]
### Fixed
- Fixed error of updating the operating environment on some devices

## [1.1.2]
### Added
- Added support for ext4 file system

## [1.1.1]
### Fixed
- Fixed error of making new user during the installation of Debian Squeeze (it also error starting VNC server)

## [1.1.0]
### Added
- Added ability to install OS on SD card (without loop device)
- Added debug mode

## [1.0.9]
### Changed
- Language of OS matched the language of interface

## [1.0.8]
### Fixed
- Fixed error of make a disk image larger than 1 GB

## [1.0.7]
### Added
- Added script <INSTALL_DIR>/bin/linuxchroot
- Added information of mounted parts in SysInfo

## [1.0.6]
### Added
- Added information of storages in SysInfo

## [1.0.5]
### Added
- ARMEL/ARMHF support for SFTP (sftp-server)

## [1.0.4]
### Fixed
- Incomplete removal

### Changed
- Interface improvements

## [1.0.3]
### Added
- Added function to reconfigure the system

### Changed
- Improved backlight control

### Fixed
- Fixed problem with permissions via SFTP from Linux

## [1.0.2]
### Fixed
- Check SSH is running in SysInfo

## [1.0.1]
### Added
- Added information about ports on the title bar
 
### Changed
- Updated packages list of base system installation
 
### Fixed
- Fixed error of disk image creation
