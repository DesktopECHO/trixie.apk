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

    git submodule update --init
    contrib/freerdp/build.sh /path/to/android-ndk-r28c

FreeRDP's source is the git submodule `contrib/freerdp/FreeRDP`. For another
version, check out its tag there, and put the version and its commit in
`build.sh`. `build.sh` applies the patches in this folder, builds FreeRDP for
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
  press holds the left button. A dragging finger within 24 dp of the
  screen's top or a side puts the pointer on that edge (`mapDragEvent`,
  `DRAG_EDGE_DP`), as a mouse reaches it, which a finger cannot: a window
  dragged to the top is maximized, to a side given half the screen, by the
  window manager. A maximized window dragged by its title bar leaves
  maximize at 3/4 of the desktop each way, or the smallest size it allows
  where that is larger, its middle under the finger and clear of both
  sides of the screen: the client asks the desktop
  first (`tear N X Y` to `trixie-text-focus`, answered `torn N` as soon as
  the X server has the new size, which the window manager then handles
  before the button; `tearPending` in `SessionView`, at most
  `TEAR_WAIT_MS`), then presses the button and drags. The window keeps its
  top. The script takes it out of maximize and then gives it its size (the
  window manager ignores a size for a window that is maximized), both
  before the button reaches the window manager. Xfce's window manager
  would restore it to the size it had before it was maximized, the whole
  screen for a window that opened maximized. The desktop is never zoomed:
  it always fills the screen (`SessionActivity` attaches no pinch detector).
  Two fingers pinch the program under them instead, and never scroll (one
  finger does). As they touch down the pointer goes between them and the
  app asks the session's script whether the window there takes touches
  (`askPinch`, "pinch N X Y", answered "pinch N 1" or "0"). Where it does,
  Chromium and Android apps' windows, the fingers go to the X server's touch
  screen as they are, once they have moved (`touch d|m|u`, through the
  script, `contrib/xorgxrdp`): the page or app pinches and pans smoothly
  around them. Elsewhere Ctrl goes down and the wheel turns, three steps up
  as the fingers get twice as far apart and three down as they get half as
  far (`PINCH_UNITS_PER_DOUBLING`), in RDP's smallest parts, which the
  container's mouse driver passes on as they are: GTK and Qt programs zoom.
  Ctrl goes up as the fingers lift, and the pointer moves a pixel and back,
  so the window under it learns that without the keyboard's focus
  (`onSessionViewZoomEnd`). Until the script has answered the fingers wait,
  and nothing is lost: the wheel turns from where they went down, and
  touches start where the fingers are. Without the script (no answer can
  come) the wheel zooms. `DoubleGestureDetector`, without a pinch detector,
  hands every move of the two fingers to `onDoubleTouchMove`; once they are
  touches, they are no two-finger tap (the right-click). Upstream scrolls
  with two fingers, a whole step per 10 pixels, wherever the last tap left
  the pointer.
- One-finger scrolling (the app asks for it, passing `finger_scroll` to
  `SessionActivity`): a finger dragged scrolls what is
  under it, as on a phone, the page following the finger (a step of the
  wheel per 82 dp, `FINGER_SCROLL_DP`, about what a step moves a page in
  Chromium and GTK at the desktop's scale), with the pointer moved first to
  where the finger went down. A flick carries on, slowing down, until a
  finger touches (`OverScroller`, `fingerScrollBy`). A finger held still for
  the long press drags instead, with the left button held, or, lifted
  without moving, right-clicks (`heldForDrag`), so windows still move by
  their title bars and text can be selected. The page moves a pixel or two
  at a time, up and down and sideways alike (the
  horizontal wheel, `onSessionViewHScrollAmount`). A drag keeps to the way
  it starts, as on a phone (`RAIL`): one that starts more than twice as far
  up or down as sideways scrolls only up and down, its flick too, and the
  other way round; one that starts slanting scrolls both ways. A finger that goes down on a window's
  title bar drags the window at once, without the hold: as it goes down the
  client asks the desktop whether a title bar is there (`at N X Y` to
  `trixie-text-focus`, answered `title N 1`, `2` for a maximized window's,
  or `0`; `TitleBarAsker`,
  `downOnTitleBar`), which the script tells from the window manager's frame
  of the window in front at that place. A window that draws its own title
  bar, as Chromium with its row of tabs, has none to tell, and still needs
  the hold; so does a finger that moves before the answer has come, or with
  no script to answer.
- The desktop stays clear of the camera's cutout, which is left black
  (`onWindowInsetsChanged` pads the session by the cutout's insets), and is
  that much smaller. On an upright phone that strip is also where a swipe
  brings Android's status bar in, so a maximized window's title bar no longer
  sits there, and dragging it does not pull down quick settings.
- Android brings its status bar in by itself after a swipe from the screen's
  top, which a finger dragging a title bar at the top of the desktop is, and
  does not tell the app (its insets do not change); on the Razer it then
  stayed. `SessionActivity.dispatchTouchEvent` watches for the swipe as
  Android does (a finger down on the bar's strip, moved down by its height)
  and hides the bar again `REHIDE_STATUS_BAR_MS` after the finger is lifted,
  asking for it shown and then hidden (asked for hidden only, while it is
  hidden as far as the app is concerned, nothing changed). Meanwhile
  `BarGuard.allowShade` lets a pull-down on the bar open the notifications;
  while they are open the bar waits.
- When the device turns, the desktop is resized to the session's new size
  once the session has been laid out at it (`sendPendingResize`), at the
  height it has with no keyboard open: a keyboard open through the turn
  leaves the session only the room above it, and the desktop would take that
  strip for its size and keep it once the keyboard closed. Opening or closing
  the keyboard never resizes the desktop.
- Through a turn the desktop is covered (`SessionActivity.coverTurn`):
  Android fades the old screen into a black view, and the view fades away,
  in a quarter of a second, once the desktop has its new size, has said
  that its windows are placed ("turned": `trixie-turn-windows` sets the
  setting `/turned` of the xfconf channel `trixie`, which
  `trixie-text-focus` passes on) and its picture has been still for a fifth
  of a second since (xrdp's updates, or the time of the container's last
  frame, `DirectDisplay.lastFrameAt`). A change of less than a hundredth of
  the picture, as a clock's or a text cursor's, does not count. Without
  "turned" the picture has to be still for half a second, and the cover
  goes after four seconds at most. The button fades back with it. On a
  OnePlus Nord N200 the screen is black for about a second: half until the
  desktop has its new size, and the rest for the windows and their drawing.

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

The tricerasplash
-----------------

The tricerasplash shows only while automatic start is on with Trixie.apk
Launcher (`Tricerasplash.setWanted`, which the app sets from the setting at
its start and when it changes): without it, `MainActivity` shows no
splash, `SessionActivity` hides its own at once, and a power-off or restart
opens no `PowerActivity`.

From the start of the container until the desktop has appeared, the whole
screen is black but for the tricerasplash (`Tricerasplash`, a view of this
module): the blue triceratops near the top (its middle a sixth of the way down, less
1 cm) and, under it, what the app's console says (`Logger` gives it the
text, `setConsole`), white with the console's marks in their colours, in the
console's font and size, the last lines as far as they fit, as a block in
the middle of the screen's width. The console's lines are shown from the
one after the start's `core/net` line on, not what comes before it, and
from the start until the desktop's client opens (`setConsoleShown`, which
`SessionActivity` turns off as it is made): the client's splash is the
triceratops alone until the desktop is there. A start that opens no client
takes the lines away 20 seconds after it is through (`hideConsoleAfter`). Android's bars are hidden under it. Three screens
show it, one after the other:

- `MainActivity`, over its own window, from a tap on START (or when it is
  opened while a start runs), until the desktop's
  client is over it. A tap on it shows the app; so does a start that ended
  without the desktop, 15 seconds later.
- `HomeActivity`, Trixie.apk Launcher's home screen, from the end of Android's
  boot. As the desktop opens, the activity that starts the client is over it
  for a moment: the app's screen is not shown in between. It shows 1.5
  seconds after the home screen is back with no client open, and not while
  the container starts or the client is on its way (`DesktopClient.isOpening`:
  the client's activity starts some seconds after it is asked for). Volume
  down held while it shows turns automatic start off and asks for another
  home screen (`HomeChooser`).
- `SessionActivity` (`tricerasplash` in `session.xml`, `splashWatch`), with
  the client's own button under it. It fades out once xrdp's picture has
  come, the desktop has said that its panel is on the screen (`panelshown`)
  and the picture has been quiet for 0.7 seconds, or 12 seconds after the
  first picture. A new desktop session opens its Whisker menu once:
  `trixie-text-focus` says so (`menucoming`), and the splash then stays until
  the menu is open, 40 seconds at most. A session that was running already
  when the activity is made again shows at once.

At a power-off or restart from the desktop (`trixie-power`, through
`ActionReceiver`), the app clears its console and opens `PowerActivity`, a
tricerasplash that shows the console from its first line
(`Tricerasplash.showWholeConsole`), not from `core/net`, as the container
stops, until Android goes down.

`DesktopClient` starts `SessionActivity` with no opening animation (`FLAG_ACTIVITY_NO_ANIMATION`, and
`ActivityOptions.makeCustomAnimation(0, 0)`), and the session's theme is black from the first frame and has
no starting window (`windowDisablePreview`; from Android 13 the launch also
asks for a plain-colour splash screen), so nothing comes between one splash
and the next.

After that the menu stays open while no program's window is shown
(`MenuHome` in `trixie-text-focus`): closed with nothing else on the desktop,
or as the last window closes or is minimized, it is opened again within two
seconds. A menu that closed because a program was started from it waits for
that program's window, 20 seconds at most.
