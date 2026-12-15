Android apps in windows of the desktop
======================================

The desktop's Android menu opens each app of the device in a window of its
own: the app runs on an Android display made for the window, which has the
window's size and follows it, and the window shows that display's picture and
sends it the pointer and the keyboard.

    contrib/scrcpy/scrcpy             Ika's scrcpy (client in C, server in
                                      Java); IKA.md lists its changes
    contrib/scrcpy/applist            trixie-applist.jar: lists Android's
                                      apps and their icons for the menu
    contrib/scrcpy/debian             the Debian packaging of both
    app/.../usr/local/bin/android-app opens one app's window
    app/.../usr/local/bin/trixie-adb  answers scrcpy's adb commands for the
                                      device the container runs on
    app/.../usr/local/sbin/trixie-scrcpy-server
                                      runs the server on Android
    app/.../usr/local/sbin/trixie-android-apps
                                      writes the Android menu's entries

    contrib/scrcpy/build.sh [ARCH...]

builds the package `trixie-scrcpy` for arm64 and armhf into
`contrib/scrcpy/out`, and puts each where the image takes it from,
`contrib/image/ARCH/usr/local/share/trixie/trixie-scrcpy.deb`. It needs a JDK,
the Android SDK and podman or docker (the script's first lines say how; a
build takes under a minute once its build container is made).
`contrib/image/tools/to-initd.sh` installs the package in the image, with
SDL 3, FFmpeg and socat from Debian. The scripts come with the app, which
installs them at every start. The package installs in `/usr/lib/trixie-scrcpy`,
apart from Debian's scrcpy. It is not part of `contrib/build-all.sh`, which
builds what the APK carries: a container that has no `trixie-scrcpy` shows no
Android menu.

How it works
------------

- The Android menu is `trixie-android-apps`' work: as root, it has Android
  list every app with a launcher icon and draw each icon as a PNG
  (`trixie-applist.jar`), and writes an entry per app in
  `/usr/local/share/applications`, with its icon in
  `/usr/local/share/trixie-android/icons`. It runs when the container starts
  (`/etc/trixie/local`, beside the rest of the start) and every 10 minutes
  (`/etc/cron.d/trixie-android-apps`), so the menu follows the apps
  installed and removed. A run takes 2 to 3 seconds: Android draws every
  icon each time, and only what changed is written. The Android category
  is the menu's first: the Whisker menu, whose categories are not sorted
  (`sort-categories`), shows it just below All Applications.
- `android-app PACKAGE` starts the client with `--raw-frames`. The server
  (uid 2000, or 1000 before Android 13) makes a virtual display and has it
  drawn into an `ImageReader`. It copies each frame into memory it shares with
  the client (`android.os.SharedMemory`, 3 frames), whose file descriptor it
  passes over an abstract Unix socket, and names the frame to show; the
  client gives each frame back when it shows the next. Nothing is encoded or
  decoded, so the picture is the display's own, pixel for pixel, at any size,
  odd ones too.
- The client draws with SDL's software renderer straight into X shared
  memory (`SDL_FRAMEBUFFER_ACCELERATION=0`). Through OpenGL every frame would
  cross virglrenderer twice, which is slower here than the copy.
- A resized window asks for a display of its content's size. The server
  gives the display a new `ImageReader` of that size, in about 20 ms, and the
  window keeps the picture it had before the resize, unscaled, from its
  top-left corner (a smaller window shows the part that fits, a larger one
  has its background around it) until frames of the new size have come,
  about 0.3 s later (the time the app takes to draw again).
  During a drag of an edge the size is asked for once the drag pauses.
- The window opens maximized (`IKA_WINDOW_MAXIMIZED=1`) and the app starts
  once the display has the maximized window's size, so it draws once.
- A window dragged by its title bar sticks to the desktop's edges once it
  is within the window manager's `snap_width` of them (`IKA_SNAP_WIDTH`,
  which `android-app` reads from xfconf): the window moves itself, so the
  window manager's own attraction does not reach it. It does not stick to
  other windows.
- The border of a window that is not maximized has its title bar's colour,
  the active one's or the inactive one's.
- The app starts without Android's animation of an opening app
  (`FLAG_ACTIVITY_NO_ANIMATION` and an empty custom animation): its window
  is new, with nothing behind it for the app to grow out of. Android's
  splash screen still shows until the app has drawn.
- A minimized window takes the display's surface away, so its app stops
  drawing.
- A window closes when its app is gone: the server asks Android 10 times a
  second what the window's display holds (Android 10 only lists every
  display's apps together, and the server picks out the display's). With no
  app there, the window is hidden at the second look and closes after a
  second, the time an app may take from one of its pages to the next. An
  app that is killed with more than one page open is started again by
  Android, and its window stays.
- A window minimized with the keyboard open comes back at the size it had
  above the keyboard: trixie-text-focus keeps it there while it is
  minimized, and the client keeps SDL from maximizing it to the whole
  desktop as it is shown, so the app's display is not resized and back.
- A finger, a trackpad or a smooth wheel scrolls an app smoothly, a few
  pixels at a time, rather than in jumps of a whole step of the wheel.
- Two fingers pinched on Trixie.apk's screen reach the app as two fingers,
  where they are; Ctrl and a mouse's wheel pinch it too.
- A window goes as soon as it has nothing to show, and what ends then ends
  unseen. The server looks at the display's tasks every 100 ms: when it finds
  none twice in a row (Back on an app's last screen), the client hides the
  window, and shows it again if an activity comes after all (an app that
  ends one screen before it opens the next); after a second without one the
  client quits. A window that is closed is hidden first too. Then the client
  closes its sockets and the server ends by itself, 50 ms later;
  `trixie-scrcpy-server` ends with it. The client kills a server only if it
  still runs after 3 seconds. Android takes the display's tasks away with the
  display, and keeps the app's process as it would any app left with Back.
- An app that moves itself to the back on Back at its first screen, as
  Android does with most apps from Android 12 and as Gmail does on Android
  11, closes its window at once too: on a phone the home screen would show,
  but the display has nothing else, so the app would stay in view and Back
  would seem to do nothing. Android 12 and later tell the server (a task
  stack listener); before, the server reads it in Android's log
  (`moveTaskToBack:`).
- The window's shape is the display's: the display does not turn by itself,
  and an app that asks for the other orientation is shown within it. When
  the device turns, a maximized window follows the desktop, and one that is
  not keeps its size and its place on the glass (`trixie-turn-windows`), so
  its display stays as it is.
- Windows opened at the same moment each get a local port of their own
  (`trixie-adb` takes a lock while it looks for a free one).
- `ANDROID_APP_VIDEO=h264` takes scrcpy's usual path instead: the display is
  encoded as H.264 video by the device and decoded by FFmpeg. Its sizes are
  even, at most 1920 pixels a side, and a resize restarts the encoder.

On a OnePlus Nord N200 (1080x2400), Clock's stopwatch in a 1080x1000 window
shows 40 frames a second with the client at 31% of one core (22 frames and
36% as video), a resize shows sharp in 0.3 to 0.45 s (0.8 s and more), an
app's window shows its picture 2.5 s after its menu entry (about 10 s), and
it goes 0.2 s after Back on the app's last screen (1.5 s).
