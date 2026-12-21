# Ika changes to scrcpy

This is [scrcpy] 5.1 with the changes that make it Ika's display client:
the desktop console, which shows the Cuttlefish main display, and the app
windows of `ika app`, which show Cuttlefish displays added for them. Ika's
options are described here, not in `scrcpy.1` or the shell completion.

[scrcpy]: https://github.com/Genymobile/scrcpy

## Options

| Option | Meaning |
| --- | --- |
| `--cuttlefish-frames-socket=PATH` | Show a Cuttlefish display from `ika_stream`'s frame socket instead of a video stream. The server still runs, for control and the clipboard |
| `--cuttlefish-display=N` | Show crosvm's display N (0-255, default 0); control goes to the Android display on that port |
| `--dpi=N` | Flex display in pixels: the device display follows the window's size at density N |
| `--window-state-file=PATH` | Save the windowed size and the fullscreen state on exit |
| `--gamekb[=SPEC]` | The keyboard and the mouse as a gamepad of the device; needs `--gamepad=uhid` |
| `--start-app=[+]info:PACKAGE` | Open PACKAGE's App info page instead of the app |

| Variable | Meaning |
| --- | --- |
| `IKA_TOUCH=1` | Left clicks and drags are sent as a finger |
| `IKA_WINDOW_ICON=PATH` | The window's icon (an app window's) |
| `IKA_LATENCY=1` | Log the frames' latency (see below) |
| `GTK_THEME` | On X11, `...:dark` gives the title bar its dark variant |

`-x` (`--flex-display`) is allowed on the Cuttlefish main display.

## Console: Cuttlefish frames

With `--cuttlefish-frames-socket`, the client reads frames from the socket of
run_cvd's `ika_stream` (`cvd-N/internal/ika_frames.sock`), and the server runs
with `video=false`.

`app/src/ika/cf_source.c` is a frame source like the video decoder. Each
message starts with a little-endian magic ("IKA" + a letter) and a version:

| Magic | Direction | Content |
| --- | --- | --- |
| `IKAH` | client | Hello, with the display it shows; version 3 adds a bitmask of what it releases: 1 the slots, 2 the DMA-BUF frames, 4 asks for timestamps |
| `IKAS` | server | A memfd of frame slots (`SCM_RIGHTS`); version 2 adds a generation |
| `IKAN` | server | A new frame in a slot: size, DRM format, stride |
| `IKAF` | server | A frame with its pixels inline |
| `IKAD` | server | A frame as a DMA-BUF (`SCM_RIGHTS`), with offset, stride and modifier; version 2 adds a frame id |
| `IKAT` | server | The next frame's timestamps: its arrival from crosvm and the send of its notice (`CLOCK_MONOTONIC`) |
| `IKAR` | client | Release of a slot (generation, slot index) |
| `IKAB` | client | Release of a DMA-BUF frame (frame id) |
| `IKAP` | client | Pause (window hidden) or resume (0) |

Frames become `AVFrame`s: packed RGB, or `AV_PIX_FMT_DRM_PRIME` for DMA-BUFs.
`app/src/interop/interop_raw.c` uploads the former and imports the latter
through EGL. Alpha is ignored.

- **Slots:** with `IKAS` version 2, frames point into the slots without a
  copy, and the client sends `IKAR` when the last reference to a frame is
  dropped; the server does not rewrite a slot until it is released. With
  `IKAS` version 1 the client copies each slot as soon as it is notified.
- **DMA-BUFs:** with `IKAD` version 2, the server keeps the guest's Wayland
  buffer of a frame (`wl_buffer.release`) until the client sends `IKAB`, so
  that the guest does not draw into a buffer the console still shows. A frame
  id of 0 means the buffer was released at once (the console was paused, for
  instance). The server holds at most three buffers per display, the depth of
  the guest's swapchain, releasing the oldest beyond that, and releases what a
  client held when it disconnects.
- **The import cache:** the guest's hwcomposer cycles through a few color
  buffers, so consecutive frames are the same handful of DMA-BUFs, each
  `IKAD` with a new fd of one of them. The interop identifies a DMA-BUF by the
  inode of its fd (`fstat`) and keeps up to 6 imported, each as an `EGLImage`
  attached once to its own SDL texture: a frame of a known buffer only
  switches the texture shown. The `EGLImage` keeps the buffer alive, so a
  frame's fd is closed, and its `IKAB` sent, as soon as the frame is no longer
  shown. A buffer that comes back with another layout is reimported, buffers
  of another size than the current frame are dropped, the least recently used
  entry is evicted when the cache is full, and `sc_texture_reset()` drops them
  all. With `-V debug`, every import is logged, and the hit and miss counts
  every 1000 frames.
- **Paused windows:** while the window is hidden (minimized or occluded), the
  client sends `IKAP`; `ika_stream` keeps the display's latest frame and sends
  it when the window is shown again.
- **Several clients:** `ika_stream` keeps the frames of each display apart
  and serves one client per display at once; a second client of the same
  display waits until the first one leaves. A server that serves one client
  with the frames of every display is handled too: the client ignores the
  other displays.
- **Latency:** with `IKA_LATENCY=1`, the client asks for `IKAT` and logs, every
  300 frames, the p50, p90 and p99 in ms of each stage: `server` (arrival from
  crosvm to the notice's send), `socket` (send to receive), `client` (receive
  to present) and `total`, with the frames skipped unshown
  (`app/src/ika/latency.c`). Both ends read the host's `CLOCK_MONOTONIC`.

## Cuttlefish displays

`--cuttlefish-display=N` shows another Cuttlefish display than the main one:
the Nth display of crosvm's GPU device, which `ika` adds at runtime with
`crosvm gpu add-displays` on its control socket (`vhost-user-gpu-control`).
The server sends control to the Android display connected to port N (the low
byte of its physical display id), waiting up to 5 s for it to appear, and
resizes it as it resizes the console's.

- The guest reports every Cuttlefish display as internal, so the WM Shell
  opens apps there in a desk, as freeform windows: the server moves such tasks
  out of the desk, fullscreen (`WMShell desktopmode moveTaskOutOfDesk`).
- The app started on a Cuttlefish display waits up to 2 s for the display's
  first resize to the window, so that it does not first draw at the display's
  full size, and `DISPLAY_READY` is held until the app has started.
- `AppEndWatcher` sends `APP_ENDED` when the display has had no app for 1 s,
  and the window closes. That counts from when Android has started the app, so
  it also closes for an app that never held the display, and at once for one
  Android did not start. Removing the display destroys its content, so closing
  an app window closes its app.
- `--start-app=info:PACKAGE` starts `APPLICATION_DETAILS_SETTINGS` for
  PACKAGE as the first page of a new task, as a Settings subpage, so that it
  shows alone, without Settings' two-pane list; `+info:` force-stops Settings
  first. `ika` uses it for an app's **App info**.

## Flex display in pixels

`--dpi=N` turns on flex display: the device display follows the window's size,
in pixels, so that it is shown 1:1 on HiDPI desktops too. The server forces
the size of the Cuttlefish display through IWindowManager (as `wm size`, and
`wm density N` once), with Android's scaling off when the size fits the
physical display: the content is drawn 1:1, centered in the physical frame,
and the client crops it. When the display has the requested size and its
configuration was dispatched, the server sends `DISPLAY_READY`.

The size, density and scaling stay on exit, and Android keeps them across
reboots, so that the next session and the next boot start at the window's
size. A server that finds a size already forced forces its density when it
starts, before the capture, so that the window never shows the content
relaid out from another density. On a display at its physical size it forces
the density right after the first size instead: SystemUI only inflates its
views again on a density change, so a density forced first would leave it
with the dimensions of the physical size (on a display wider than 1500 dp, a
status bar clock half again as large) once the size changes.

`app/src/ika/flex.c` debounces the requests while the window is resized. The
window holds a blurred preview of the last content until the guest has drawn
the new size: `DISPLAY_READY`, two frames since the request (a resize first
shows the app's previous buffer in the resized display, then its redraw), and
no new frame for 120 ms, or 1 s after `DISPLAY_READY` at most. Then the blur
fades out. The first content fades in from the Android theme's background.
Flex-display windows are shown 1:1, so their textures have no mipmaps.

## Device messages

| Message | Meaning |
| --- | --- |
| `DISPLAY_READY` | The display has the requested size, and its configuration was dispatched |
| `APP_ENDED` | The display's app is gone |
| `THEME_BACKGROUND` | The Android theme's background color: the window's background (unless `--background-color` is given), the border's shade, and the color the flex preview holds and reveals from |

## Windows

- **Borderless windows** (the console): resize edges, 4 px outside the
  content and 16 px along it at the corners, none when the window opened
  fullscreen; a 1 px border (scaled on HiDPI displays) whose color follows the
  theme; a drag area in the
  top-left corner, 5% of the screen's width by 2.5% of its height.
- **Every window:** a quick click in the top-left corner (under 220 ms and
  8 px) leaves fullscreen or maximized, and never reaches Android; a minimum
  size of 360×540 logical pixels; F11 toggles fullscreen, as MOD+F does.
- Once a resize settles, the window's size is snapped to even pixels.
- In pixel mode, the area around the content takes the color of the frame's
  top-right pixel.
- `--window-state-file=PATH` saves `version=1`, `width`, `height` and
  `fullscreen` on exit, for `ika` to reopen the window as it was.

## Input

- **Primary clicks** are injected as mouse events, not touch, for desktop
  apps. With `IKA_TOUCH=1`, left clicks and drags are sent as a finger.
- **Mouse capture:** with `--mouse=uhid`, or a keyboard gamepad that uses the
  mouse, the window captures the pointer. Tapping MOD (Left Alt or Left Super)
  releases it and takes it back; with `--mouse=uhid` a click also takes it
  back.
- **UHID gamepads** are named `Ika Emulated GamePad`, with the Xbox 360
  controller's IDs, 045e:028e (`app/src/uhid/gamepad_uhid.c`). A stick moves
  in one HID report: the gamepad processor has an optional
  `process_gamepad_stick` op, which the UHID and AOA gamepads implement.
- **Special keys:** with `--keyboard=sdk`, these are injected as Android's
  keycodes (`app/src/keyboard_sdk.c`): Mute, Volume Up and Down (`VOLUME_*`),
  the media keys (`MEDIA_*`, Eject included), F1 to F12 (F11 stays the
  fullscreen shortcut), Insert, Print Screen (`SYSRQ`, a screenshot), Pause
  (`BREAK`), the lock keys, Cut, Copy, Paste, Help, the context menu key
  (`MENU`), the browser keys (`BACK`, `FORWARD`, `HOME`, `REFRESH`, `SEARCH`,
  `BOOKMARK`) and Power, Sleep and Wake (`POWER`, `SLEEP`, `WAKEUP`).
  `AKEYCODE_REFRESH` (285) joins `android/keycodes.h`. `--keyboard=uhid` passes
  a standard keyboard's keys only: the HID keyboard has no usages past 0x65.

### Keyboard gamepad

`--gamekb[=SPEC]` (with `--gamepad=uhid`) makes the keyboard and the mouse a
gamepad of the device too; other keys still type
(`app/src/ika/keyboard_gamepad.c`).

- **Controls:** `left_stick_up`, `left_stick_down`, `left_stick_left`,
  `left_stick_right`, `dpad_up`, `dpad_down`, `dpad_left`, `dpad_right`,
  `right_stick_up`, `right_stick_down`, `right_stick_left`,
  `right_stick_right`, `a`, `b`, `x`, `y`, `start`, `back`, `guide`,
  `left_shoulder`, `right_shoulder`, `left_stick`, `right_stick` (the sticks'
  clicks), `left_trigger`, `right_trigger` and `walk` (held, it caps the
  sticks' deflection).
- **SPEC** gives the keys of each control as `control=key/key,control=key`.
  Keys are SDL scancode names, physical positions on a US layout, with `_`
  for a space (`Keypad_Enter`), or the mouse's `Mouse_Left`, `Mouse_Right`,
  `Mouse_Middle`, `Mouse_X1`, `Mouse_X2`, `Wheel_Up`, `Wheel_Down`,
  `Wheel_Left` and `Wheel_Right` (a wheel notch presses its control for
  40 ms). Unknown keys and controls are reported and skipped, as is a key
  given to a second control. A key pressed with Ctrl, Alt or Super types.
- **Settings in SPEC:**
  - `mouse_stick=right|left|off` (`off`) moves that stick with the mouse, as
    a velocity: full deflection at 32 pixels per 8 ms at
    `mouse_sensitivity=100`, back to the center 24 ms after the mouse stops,
    the stick's keys winning while held. Walk does not cap it.
  - `ramp_ms=N` (`0`) pushes a stick from its center to its target over N ms,
    as a thumb does, and back at once.
  - `walk_percent=N` (`50`) is the sticks' deflection with `walk` held.
  - `socd=last|neutral` is what two opposite directions held together do,
    the last pressed or nothing, for every pad; `socd_dpad`,
    `socd_left_stick` and `socd_right_stick` set one pad.
- **The mouse:** with `mouse_stick` set, the gamepad takes the mouse: the
  window captures the pointer, and while it is captured the mouse's motion,
  buttons and wheel reach the gamepad in the input manager, unmapped buttons
  dropped, a button pressed before the capture released where it was
  pressed. A HID mouse then gets nothing. When the window lets the pointer go
  (the capture key, the focus loss), the gamepad releases the mouse's buttons
  and wheel and centers the mouse's stick. With `mouse_stick=off`, mapped
  mouse buttons and wheel do nothing, and the mouse works as usual.
- **The timer:** an SDL timer (`SC_EVENT_GAMEKB_TIMER`) sends one report every
  8 ms while a stick ramps, while the mouse moves a stick, and while a wheel
  notch is held.
- **Without SPEC:** WASD is the left stick, the arrows the D-pad, IJKL the
  right stick, Space is A, Esc is B, C is X, V is Y, Enter or Keypad Enter is
  Start, Backspace is Back, Q and E are the shoulders, Z and X the triggers,
  Left Shift and F the sticks' clicks, Tab is walk.
- **As a physical pad:** the D-pad and the sticks are apart, a stick on a
  diagonal is as far from its center as on an axis (a round gate), no pad
  points two opposite ways, and a control stays pressed while any of its keys
  is held. A held key is released whatever modifier is down by then, and
  every key when the window loses focus, so no button stays pressed on the
  device.

`ika` passes its own SPEC: the keys and settings of `[keyboard_gamepad]` in
`ika.ini`, or of a game's `controller.ini`, whose defaults have a 100 ms ramp
and map the mouse's buttons to the triggers and a stick click and its wheel to
the shoulders, with `mouse_stick=off`: those mouse keys work only once a game's
mapping sets a stick for the mouse.

## Server

- `com.genymobile.scrcpy.IkaAppIcons` renders the icons of the launchable apps
  and lists the games, for `ika app sync`.
- Each client pushes its own server jar (`scrcpy-server-<scid>.jar`), so that
  clients starting at the same time do not break each other.

## Client and build

- `ika` reopens the console when scrcpy exits with status 2, a device
  disconnection, as after a guest reboot.
- Log lines on stdout are flushed one by one, so that `~/ika/console.log` is
  up to date.
- `app/deps` holds Ika's pinned static FFmpeg, SDL, libusb and dav1d builds,
  shared with crosvm.
- No VA-API: Ika's windows show raw frames, so scrcpy never decodes video with
  the GPU; `--hwdec` keeps only the Windows and macOS decoders.
- `app/tests/test_keyboard_gamepad.c` tests the keyboard gamepad, in a debug
  build (`meson test`).

## Trixie.apk

Changes for Trixie.apk, where the client runs in a Debian container on the
Android device whose apps it shows (`contrib/scrcpy/README.md` there):

- `--raw-frames`, with `--new-display`: the server sends the display's frames
  uncompressed, through memory it shares with the client
  (`RawDisplayStreamer`), with the frame socket's protocol
  (`app/src/ika/cf_source.c`, which also connects to an abstract socket,
  `@name`). The server listens on the abstract socket `scrcpy_frames_<scid>`.
  The display takes any size, the app starts once the display has the
  window's size, and a hidden window stops the display.
- With such frames the window asks for its exact size, odd ones too, and is
  not snapped to even sizes. The preview it holds is not blurred or scaled:
  the picture taken before the resize is drawn 1:1 from its top-left corner,
  cut to the window, with the window's background around it in a larger
  window. A frame of the size asked for ends the hold 100 ms later, with no
  fade, and a resize with no mouse button held is asked for at once.
- Under its own title bar the window's border goes around the bar too, and is
  the bar's colour 7% of the way to white, as libadwaita outlines its windows,
  instead of a shade of the theme's background, so that it stands out from a
  dark desktop. The window manager moves the window
  by that bar (the hit test answers `SDL_HITTEST_DRAGGABLE` there, off its
  buttons), so it does what it does for its own title bars: out of
  maximize, a half of the screen at the left or right edge, maximized at
  the top, and its attraction to the screen's edges.
- `--start-app` starts the app without Android's animation of an opening
  app (`Device.launchOptions`).
- `IKA_WINDOW_MAXIMIZED=1` maximizes the window as soon as it is shown, and
  the display's first size is the maximized one.
- From Android 14 the new display does not take the top focus from display
  0 (`VIRTUAL_DISPLAY_FLAG_STEAL_TOP_FOCUS_DISABLED`), so a key typed into an
  app's window does not leave Trixie's own window without focus, and its
  keyboard keeps typing.
- While the window is minimized, SDL is told whether the window manager has
  it maximized (`_NET_WM_STATE`, through an X11 event hook): SDL otherwise
  maximizes a window again as it is shown if it was maximized as it was
  minimized, even when `trixie-text-focus` took it out of that meanwhile to
  keep its size above the keyboard. Sizes the window is given while
  minimized are followed once it is shown, at the size it has then.
- The wheel scrolls smoothly: the same X11 event hook reads the X server's
  smooth scrolling from XInput2's motion events (the pointer's scroll
  valuators, which SDL asks for on the window) and passes each change on as a
  wheel event of that fraction of a step. SDL 3.2 reads the wheel only as
  buttons 4 to 7, a whole step each, so an app scrolled in jumps, a step at a
  time as a finger's small turns added up; once smooth scrolling comes, those
  buttons are dropped.
- A finger on the X server's touch screen is one pointer in the app. The X
  server also makes a click of the left button of a touch's first finger,
  and a window manager that takes clicks on its windows (xfwm4) hands that
  click on to the window, just ahead of the finger: the app got a mouse's
  button held where the finger went down and the finger beside it, and a
  drag did not scroll. Where the X server has a touch screen, a press of
  the left button waits up to 10 ms for a finger; with one, the press, its
  release and the pointer's moves between them are left out.
  So is the pointer's move to the finger, which the X server makes wherever
  the pointer was elsewhere before, and which can come as the finger lifts:
  Android cancels a finger's touch when a mouse moves during it, so the first
  tap at each new place was lost.
- Trixie.apk's pinches come as the X server's touches (its touch screen,
  `contrib/xorgxrdp`), which SDL gives as fingers and the console passes to
  the app as its own. Ctrl and the smooth wheel over the window (a mouse's,
  or a pinch where the X server has no touch screen) pinch the app: two fingers around the pointer, along the
  display's longer side, at least 32 mm apart at the display's density, as
  Android pinches only with fingers 27 mm apart or more, and at most 90% of
  its length. Three steps up take them twice as far apart, three down half
  as far; at either end they are lifted and put down again halfway, so a
  pinch goes on. They lift once a motion event of the window says Ctrl is
  up: X tells a window the keys held with each move, also without the
  keyboard's focus, and Trixie.apk moves the pointer as a pinch ends.
- `IKA_TITLE_BAR=FOLDER` has the window draw its own title bar from an xfwm4
  theme's images, with a Back button, and name its height in the window
  property `_TRIXIE_TITLE_BAR`. On a portrait screen the bar has no Minimize
  button, as the desktop's own windows have none there.
- The server reports a new display without an activity at once (`APP_AWAY`,
  `AppEndWatcher`, which now looks every 100 ms), before it reports the app
  ended a second later: the client hides the window meanwhile, and shows it
  again if an activity comes.
- `TaskBackWatcher` reports the app ended at once when it moves a task of the
  new display to the back (Back at an app's first screen): the task stays on
  a display that has nothing else, so `AppEndWatcher`'s count misses it. From
  Android 12 an `ITaskStackListener`'s `onTaskMovedToBack` (a binder that
  answers that transaction alone, with this Android's transaction code);
  Android 10 and 11 tell no listener, so the server reads
  `ActivityTaskManager`'s `moveTaskToBack:` lines in the log.
- The client gives the server 3 seconds to end by itself before it kills it,
  and the raw frames' server does not wait for its accept thread.
- A maximized window has no border around its content, as a full-screen one;
  a window that is not keeps its 2 pixels.
