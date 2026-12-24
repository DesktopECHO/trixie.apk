Touches in Chromium without a mouse move
========================================

An X server has the first finger on a touch screen move the mouse pointer
too, for the programs that know only a mouse. A window that takes touches
gets the touch, and before it the pointer's move to where the finger is,
marked as made from a touch (`XIPointerEmulated`). Chromium passes that move
on to the page as a mouse's. YouTube's mobile player shows a video's controls
as a mouse moves over it, and a tap on the video turns them on or off: the
move showed them, and the tap that followed hid them again a twentieth of a
second later.

`libtrixie-touch.so` leaves those moves out. Chromium reads its events with
libxcb's `xcb_poll_for_event()` and `xcb_poll_for_queued_event()`; the library
has functions of those two names, which call libxcb's and drop a move with
that mark. A mouse's own moves have no mark and go through, and Chromium makes
the mouse events a page expects of a tap itself, after the touch.

`/etc/chromium.d/trixie-touch`, which the app puts in the container, adds the
library to Chromium's `LD_PRELOAD`. Programs that Chromium starts inherit
that, so the library looks at the program it is in, and passes every event on
in any but Chromium. The app brings it built (`contrib/libs/build.sh`), from
`/usr/local/src/trixie/trixie-touch.c`.

The app had a move of its own there, which it sent as the finger lifted so
that the desktop's mouse is where the pointer is. It sends that just before
the mouse is used next now (`SessionInputManager.sendMouse`).

A new window's first picture
----------------------------

On Turnip, Chromium's menus opened but were not to be seen until something in
them changed, so the ⋮ button seemed to need more than one tap. Chromium draws
there through Zink, with the GPU's timer queries turned off
(`etc/chromium.d/trixie-gpu` in the image), as full screen goes wrong with
them. Without them the first picture Chromium makes of each new window is
empty, and only the second is right.

So the library sees a window of Chromium's open (`MapNotify`), and a thread
with an X connection of its own asks Chromium to draw it again (an `Expose`
event) until the window has a picture: after 80 ms, then every 40 ms for half
a second, then every 250 ms for three seconds at most. It does so only where
`GALLIUM_DRIVER` is `zink`. On a Razer Phone 2 a menu shows about 150 ms after
its window opens, when the empty picture came.

Seen on a Razer Phone 2 with Chromium 150 and YouTube's mobile site: five of
five taps left the controls hidden without the library, and none with it.

No tooltips
-----------

Trixie's GTK programs show no tooltips (`etc/skel` in the image). Chromium has
no switch or policy for its own, those of its buttons and those of a page
(`title`). Each is a window of the type `_NET_WM_WINDOW_TYPE_TOOLTIP`.

Chromium sends all it asks of the X server with libxcb's `xcb_send_request()`,
so the library has a function of that name too. It remembers the windows that
get this type, and where Chromium asks to show one (`MapWindow`), the X server
gets a request that does nothing (`NoOperation`) in its place, as both sides
count the requests. Chromium goes on as if the tooltip were there. Menus and
the lists of a page's fields have other types and open as before.

Seen with Chromium 150 on a OnePlus Nord N200 (arm64) and a Fire 7 (armhf):
of 18 times the pointer rested on a page or a button, 18 and 17 showed a
tooltip without this, and none with it.

A window that fits a narrow screen
----------------------------------

A window of Chromium's is never narrower than 500 pixels at a scale of 1, and
Chromium takes its scale from the desktop's text size (`Xft/DPI`), times
GTK's own scale. The desktop's text follows Android's font size. On a moto
e20 with a font size of 1.15 the window was 774 pixels wide on a screen of
720, so its sides were cut off, the Back button with them.

Chromium asks GTK for the text size (`gtk-xft-dpi`) with GLib's
`g_object_get()`, as it starts and each time the setting changes. The library
has a function of that name, which answers Chromium with no more than fits
the short side of the screen. So Chromium is drawn a little smaller there (8%
on that moto e20), and only there. Other programs keep the size the user
chose, and Chromium follows when the session moves to a computer's screen and
back.
