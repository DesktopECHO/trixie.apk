The desktop's picture through shared memory
===========================================

Through xrdp a frame of the desktop is captured by the X server, encoded by
xrdp, sent over RDP, decoded by the app's client and drawn, all on the
device's own cores, one frame at a time: a Razer Phone 2 brings 5 to 8
frames a second of a full-screen video to its 2560x1440 screen that way, a
Fire 7 8 of an animation. Here the picture skips xrdp: the X server copies
the rows that changed into memory the container shares with the app, and
the app copies them to the screen.

    app/.../usr/local/bin/trixie-fb   in the desktop session (Python): asks
                                      the X server what changed and has
                                      it written to the shared memory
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

`touch /etc/nofb` in the container: `trixie-fb` is not started at the next
desktop session, and a running one stops connecting. A computer that
connects through RDP is not affected either way: `trixie-fb` hands the
picture only to the app on the same device.
