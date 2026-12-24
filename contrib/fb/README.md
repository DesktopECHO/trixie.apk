The desktop's picture through shared memory
===========================================

Through xrdp a frame of the desktop is captured by the X server, encoded by
xrdp, sent over RDP, decoded by the app's client and drawn, all on the
device's own cores, one frame at a time: a Razer Phone 2 brings 5 to 8
frames a second of a full-screen video to its 2560x1440 screen that way, a
Fire 7 8 of an animation. Here the picture skips xrdp: the X server draws
the desktop's windows into memory the container shares with the app, and
the app copies what changed to the screen.

    app/.../usr/local/bin/trixie-fb   in the desktop session (Python): the
                                      desktop's compositor; has the X
                                      server draw the windows into the
                                      shared memory, tells the app what
                                      changed
    app/.../usr/local/bin/trixie-xfwm4  starts Xfce's window manager
                                      without its own compositor
    contrib/fb/trixie-fb.c            libtrixie-fb.so, in the app: listens
                                      for trixie-fb, maps the memory, draws
    freerdp/.../DirectDisplay.java    shows the surface, tells the session
    freerdp/.../DirectView.java       the surface, under the session view

    contrib/fb/build.sh NDK

builds the library for armeabi-v7a and arm64-v8a, for Android 5.0 and newer,
into `app/src/main/jniLibs`. `trixie-fb` needs no build: it calls Xlib
through Python's ctypes, so the app carries one script for both kinds of
container, and installs it at every start with its other scripts.

How it works
------------

- The app listens on the abstract Unix socket `trixie-fb` while its session
  is on the screen. `/etc/xrdp/startwm.sh` starts `trixie-fb` with the
  desktop session, and it tries to connect once a second.
- Each side checks the other. `trixie-fb` takes only a listener that runs as
  the app's Android user ID, which the app writes to `/etc/trixie/app-uid`
  at each start: another app that listened on the name would otherwise get
  the screen. The app takes only a connection from a user ID below 10000,
  where the container's users are and other apps are not.
- The memory is a file in the container's memory that `trixie-fb` makes
  (memfd, or a file without a name in `/dev/shm` on a kernel before 3.17).
  It attaches the file to the X server (MIT-SHM, by file descriptor) and
  sends the descriptor to the app with the picture's size: the X server
  writes the rows where the app reads them, and nothing is copied between.
  Where the X server cannot attach it, or the app cannot map it (Android's
  access rules may forbid a file from elsewhere), the app makes Android's
  shared memory (ashmem), which an X server cannot map, and `trixie-fb`
  copies the rows to it from a segment of its own.
- `trixie-fb` sends the next frame only after the app has drawn the one
  before, so neither reads what the other writes, and a device that draws
  slowly gets fewer, larger frames. `trixie-fb.c` and `trixie-fb` describe
  the messages.
- A picture that changed over half the screen 40 times or more in the last
  second, while no key, button, pointer or touch came in that second, is
  sent 30 times a second: a 60-frame video or an animation then costs the X
  server's copy, `trixie-fb` and the app half as much. `trixie-fb` asks the
  X server for every device's input (XInput 2's raw events) to know, and
  the first touch brings the full rate back. A key or a button held down
  counts as input for as long as it is held, as in a game.
- The surface's buffers are upright on the panel, not on the turned screen.
  With the device held the other way than its panel is built, the app turns
  the picture as it copies it and says how the buffer is turned, so
  Android's compositor has nothing to turn; one that cannot turn a buffer
  in hardware would draw every frame with the GPU. Android 8 has a call for
  that; before it the window is told through `perform()`.
- The surface and its buffers keep their size when the desktop gets lower
  at the same width, as it does while Android's keyboard is open and the
  desktop ends at it: the lower picture is drawn at the top, and the rows
  under it, which the keyboard is over, keep what they showed (the canvas in
  `trixie-fb.c`, `DirectView`). The desktop's new size reaches the client
  from xrdp and the picture of that size from `trixie-fb`, at different
  moments; a surface that changed size with one and buffers that changed
  with the other were stretched to each other in between.
- After the screen changed size it is black until the desktop has drawn
  itself again. `trixie-fb` sends the first frame of the new size once
  nothing has changed for 0.12 seconds, 0.6 seconds after the change at the
  latest; the client shows the picture of the size before until then.
- When the first frame is on the surface, the session view stops drawing
  and the client sends xrdp RDP's Suppress Output; xorgxrdp then captures
  nothing and xrdp encodes nothing. When `trixie-fb` goes, or is silent for
  six seconds, the client has xrdp send its picture again.

The compositor
--------------

`trixie-fb` is the desktop's compositor, in place of Xfce's. With Xfce's, a
window that changed was copied three times before the app had it: to the
compositor's picture of the screen, from there to the screen, and from the
screen to the shared memory. Now the X server draws it once, into the
shared memory. A scrolling window went from 48 to 59 frames a second on a
OnePlus Nord N200, and from 15.5 to 17 on a G-Box Q3.

- The X server keeps every window in memory of its own (Composite) and
  tells `trixie-fb` what changed in each (DAMAGE). `trixie-fb` has it draw
  what changed (RENDER): the solid windows from the top one down, each only
  where none above covers it, then the windows that let others show
  through, from the bottom one up.
- A window is as solid as `_NET_WM_WINDOW_OPACITY` says, on the window or
  on the program's window inside the window manager's frame, whichever was
  set last. Trixie's own programs keep a window unseen that way until it is
  in its place, and fade the menu and the panel.
- The session starts `/usr/local/bin/trixie-xfwm4` as its window manager,
  which starts xfwm4 with `--compositor=off`. An xfwm4 started another way
  finds a compositor running and leaves its own off too.
- While the app shows the picture, the screen itself (the root window),
  which xrdp sends and a screenshot reads, gets what changed once the
  picture has been still for 0.05 seconds, and 0.1 seconds after a change
  at the latest. A program that needs the screen as it is this moment
  copies the picture's pixmap: its number is the property
  `_TRIXIE_FB_PICTURE` of the window that owns the selection
  `_NET_WM_CM_S0`. The panel and the menu do, for their dissolves
  (`trixie-dialogs.c`, `trixie-text-focus`).
- With no app to show the picture, as when the desktop is used from a
  computer or `/etc/nofb` is there, `trixie-fb` draws into a pixmap of the
  X server's and copies what changed to the screen at once, and xrdp sends
  it from there.
- Windows have the shadows Xfce's compositor gave them, to within one
  level of 255 in any pixel. The rules are xfwm4's: a program's window that
  is not maximized, fullscreen, kept below the others or the desktop, when
  it has a frame, or else neither a shape nor pixels that say how solid
  they are; a popup window with neither of those that does not cover the
  screen; a panel without a shape. The settings are xfwm4's too: Window
  Manager Tweaks' three switches (`show_frame_shadow`, `show_dock_shadow`,
  `show_popup_shadow`), and the window theme's `themerc` for how dark a
  shadow is and where it lies (`shadow_opacity`, `shadow_delta_*`).
  `trixie-fb` starts before the session's settings service and cannot ask
  it, so `trixie-screen-fit` puts those settings and the theme's name in
  the root window's property `_TRIXIE_XFWM4_SETTINGS`, at its start and at
  each change, and a shadow follows a switch at once. Until the property is
  there, `trixie-fb` takes them from the file the service keeps
  (`~/.config/xfce4/xfconf/xfce-perchannel-xml/xfwm4.xml`).
- A shadow is black, as solid at each pixel as two small pictures
  multiplied say: one a pixel high with the shadow's darkness from left to
  right, one a pixel wide with it from top to bottom. The X server draws it
  where the picture changed, over what is below the window.
- Window Manager Tweaks' five sliders work as with Xfce's compositor, by
  xfwm4's rules, and come the same way as the shadows' settings. "Opacity
  of window decorations" (`frame_opacity`) makes a window's frame
  see-through and leaves what is in it. "Opacity of inactive windows"
  (`inactive_opacity`) is for every program's window but the active one,
  which the root window's `_NET_ACTIVE_WINDOW` names; not for the desktop,
  panels, utility and splash windows. "Opacity of popup windows"
  (`popup_opacity`) is for windows the window manager leaves alone, such
  as menus, that do not ask for an opacity themselves. A program's window
  that has the property `_NET_WM_WINDOW_OPACITY_LOCKED` stays as it asked.
- "Opacity of windows during move" and "during resize" (`move_opacity`,
  `resize_opacity`): xfwm4 does not say that the user moves a window, so
  `trixie-fb` takes it from what it sees. A program's window that moves or
  changes size for the second time while a mouse button or a finger is
  down is being moved or resized, until that is up. A window moved with
  the keyboard, or from its menu's "Move" without a button held, stays
  solid.
- Not done, of what Xfce's compositor did: the pictures of windows in the
  Alt+Tab list, which shows the programs' icons instead; zooming the
  desktop with Alt and the wheel, which Trixie has off; and making one
  window more or less see-through with Alt and the wheel over it. "Enable
  display compositing" in Window Manager Tweaks changes nothing.
- When another compositor runs already, `trixie-fb` leaves the windows to
  it and has the X server copy the rows that changed off the screen. If
  `trixie-fb` ends, the X server puts the windows back on the screen, and
  no compositor draws them until the next desktop session.

xrdp's two quirks
-----------------

- xrdp passes "send no picture" to the X server only if the X server is
  already connected to it. Asked earlier, it remembers the request and
  sends the picture anyway, and repeating the request changes nothing. So
  when xrdp's frames arrive while the direct picture is shown, the client
  sends "send it again" and then "send none", once a second at most.
- xrdp turns down a change of the desktop's size while it was asked to send
  no picture. The client asks for the picture again before it asks for a
  new size, as when the device turns, and for none again three seconds
  later.

Turning it off
--------------

`touch /etc/nofb` in the container: `trixie-fb` stops connecting to the
app, and xrdp sends the picture. It still draws the windows. A computer
that connects through RDP gets the picture from xrdp either way:
`trixie-fb` hands it only to the app on the same device.

`touch /etc/nocompositor`: from the next desktop session Xfce's compositor
draws the windows, and `trixie-fb` has the X server copy the rows that
changed off the screen. With both files there `trixie-fb` is not started.
