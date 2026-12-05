FreeRDP in Trixie.apk
=====================

Trixie.apk shows the container's desktop in its own RDP client: FreeRDP
3.33.1 (Apache 2.0 for the libraries, MPL 2.0 for the Android Java code),
built for Android 5.0 (API 21) and newer.

    freerdp/                       the Gradle module: FreeRDP's session screen
    app/src/main/jniLibs/<ABI>/    FreeRDP's native libraries, from build.sh
    app/.../DesktopClient.java     opens the desktop and logs in
    app/.../DesktopActivity.java   what /etc/trixie/local starts
    freerdp/.../presentation/BarGuard.java   keeps Android's quick settings and notifications off the desktop (a helper run as root)

Building the native libraries
-----------------------------

    git clone --depth 1 --branch 3.33.1 https://github.com/FreeRDP/FreeRDP.git
    contrib/freerdp/build.sh FreeRDP /path/to/android-ndk-r28c

`build.sh` applies the patches in this folder, builds FreeRDP for
armeabi-v7a and arm64-v8a against API 21 and copies the libraries to
`app/src/main/jniLibs`. It downloads OpenSSL, OpenH264 and cJSON at the
versions FreeRDP pins, and needs cmake, ninja, pkg-config, perl and make. It
takes about ten minutes. Then build the app as usual.

What is built:

- H.264 through OpenH264, for a connection that asks for it; the app's own
  connection takes RemoteFX (app/src/main/java/com/desktopecho/trixie/
  DesktopClient.java). FreeRDP's decoder for the device's own hardware
  (MediaCodec) is experimental upstream: on the N200 (Snapdragon 480) it
  released its codec after the desktop's first resize and dropped every frame
  after that, leaving the screen black.
- Sound and microphone through OpenSL ES, which every Android version has.
  AAudio, which Android 8 brought, is left out: built for API 21, FreeRDP
  finds no AAudio.
- A call that has the server stop sending the screen, and send it again
  (`0002-android-suppress-output.patch`: RDP's Suppress Output, which
  FreeRDP's Android library does not offer). The session uses it while the
  desktop's picture comes through shared memory (contrib/fb).
- No camera channel (`0001-android-camera-channel-optional.patch` makes it
  optional upstream's build): it needs the NDK's Camera2 library, Android 7.
- No FFmpeg, Opus, PNG, WebP or JPEG: xrdp sends sound as PCM and the screen
  as H.264 or RemoteFX. cJSON stays, as FreeRDP would look for another JSON
  library without it.

The Java code
-------------

`freerdp/` is FreeRDP's `client/Android/Studio/freeRDPCore` without what
Trixie does not use: the bookmark database (Room and SQLCipher, which need
Android 6), the home, bookmark, shortcut, help and about screens, printing,
the keyboard accessibility service and the external display picker. The
changes to the rest:

- `DirectDisplay` and `DirectView` show the desktop's picture from shared
  memory on a surface under `SessionView`, which then draws nothing, and
  `SessionActivity` has xrdp send no picture meanwhile (contrib/fb says
  how, and what it does about xrdp's two quirks).
- `SessionActivity` takes its connection as a `BookmarkBase` in the extra
  `PARAM_BOOKMARK`, and listens to the connection's events itself, without a
  ViewModel.
- `GlobalApp` is no longer the application: `init()` sets it up when the
  first session starts, and it leaves the app's day and night theme alone.
- Calls that need Android 6 or 7 are guarded (mouse button events, pointer
  icons), and `ContextCompat` and `ActivityCompat` ask for permissions.
- The clipboard's image provider has the app's own authority, so it does not
  clash with an installed aFreeRDP.
- Touch works as on a touch screen desktop (`SessionView`): a finger dragged
  across the desktop drags with the left button held, as a mouse does, so a
  window moves by its title bar at once, and a long press right-clicks, with
  a short vibration, once the finger has rested 400 ms (`setLongPressTimeout`
  in `SessionView`; at the detector's own 200 ms a finger that paused before
  dragging a title bar right-clicked it instead). Upstream, a one-finger drag pans the view and a long
  press holds the left button. Pinch-to-zoom is off: the desktop always
  fills the screen, and two fingers only scroll (`SessionActivity` attaches
  no pinch detector, and `DoubleGestureDetector` treats fingers moving apart
  as a scroll without one). Two fingers scroll smoothly: the wheel turns as they
  move, in tenths of a step (the smallest xorgxrdp takes; xrdp sends a
  session's wheel as smooth scrolling), a step per 40 dp
  (`TOUCH_SCROLL_DP`). Upstream sends a whole step per 10 pixels, under a
  millimetre on a dense screen. The pointer moves between the fingers as they
  touch down (`onDoubleTouchDown`), so what is under them scrolls; upstream
  turns the wheel wherever the last tap left the pointer.
- The desktop stays clear of the camera's cutout, which is left black
  (`onWindowInsetsChanged` pads the session by the cutout's insets), and is
  that much smaller. On an upright phone that strip is also where a swipe
  brings Android's status bar in, so a maximized window's title bar no longer
  sits there, and dragging it does not pull down quick settings.
- When the device turns, the desktop is resized to the session's new size
  once the session has been laid out at it (`sendPendingResize`), at the
  height it has with no keyboard open: a keyboard open through the turn
  leaves the session only the room above it, and the desktop would take that
  strip for its size and keep it once the keyboard closed. Opening or closing
  the keyboard never resizes the desktop.

`./gradlew :freerdp:lintDebug` checks the module against API 21; it reports
no errors.

Logging in
----------

`DesktopClient` connects to 127.0.0.1:3389 as the container's user with
uid 1100 (from the container's `/etc/passwd`) and a password. xrdp's
`[Xorg]` section takes the name from the client (`username=ask`), and
`/usr/local/sbin/android-local`, which `/etc/pam.d/xrdp-sesman` runs first,
lets that user in from the loopback address without checking the password.
The client accepts xrdp's certificate without asking (`/cert:ignore`), so
the desktop opens with no prompt at all.
