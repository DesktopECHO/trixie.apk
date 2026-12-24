Scrolling in small parts
========================

xrdp hands a session's mouse wheel to the X server as smooth scrolling, in
RDP's units: 120 a step of the wheel. xorgxrdp's mouse driver
(`xrdpmouse_drv.so`) divides each turn by 10 and rounds it to a whole number,
at least 1, so the smallest turn it passes on is a tenth of a step: in
Chromium, about 24 pixels of the page on a phone. A finger dragged on the
desktop (One-Finger Scrolling) turns the wheel as it moves, so
the page moved in jumps of that size, every other frame when the finger was
slow.

Trixie.apk's change keeps the division and leaves out the rounding: the driver
passes the turn to the X server as a fraction, which X takes. The app's
client then turns the wheel in single units, and programs that scroll
smoothly (Chromium, GTK, Qt) move a pixel or two at a time. A step of a
computer's mouse wheel, 120, scrolls as far as before; a trackpad's small
turns, which were rounded up to tenths, now scroll as far as they are.

Pinching with two fingers
=========================

RDP has no touches of more than one finger, and Ctrl and the wheel, which
the app sent for a pinch, zoom Chromium in its fixed steps (110%, 125%...),
laying the page out again at each. The driver has a second device for it, a
touch screen: the X server's configuration (`xrdpdev/xorg.conf`, installed
as `/etc/X11/xrdp/xorg.conf`) gets an `InputDevice` "xrdpTouch" of this
driver with `Option "Touch" "on"`, sending core events. That device has two
absolute axes, ten touches and the direct-touch mode of a touch screen, and
listens on `/tmp/.trixie-touch-DISPLAY`, a socket only the container's user
reaches (mode 0600), for lines of its fingers in desktop pixels:
`d ID X Y` as finger ID (0 to 9) touches, `m ID X Y` as it moves, `u ID` as
it lifts. Fingers still down as the connection ends are lifted.

The session's script, `trixie-text-focus`, connects to it. As two fingers
start a pinch, the app asks the script whether the window between them
takes touches (Chromium, and an Android app's window, whose console passes
them to the app as its own fingers): where it does, the app sends the
fingers through the script, and the page or app pinches and pans smoothly
around them, as on a phone; elsewhere it keeps Ctrl and the wheel (GTK and
Qt programs zoom with those). A finger that moves alone still scrolls, as
before: the touch screen only has the pinches.

The X server places a touch by scaling the touch screen's axes to its
desktop, a box of all its screens it works out as it starts (800x600 for
xrdp's) and again when a driver tells it of a resize. xorgxrdp resizes the
screen to the client's without telling it, so a touch at 800,1800 on a
1080x2273 phone landed at 593,475: Chromium saw two fingers several times
closer than they were, and only pinched once they were near the screen's
edges. The change has xorgxrdp's resize (`rdpRRScreenSetSize`,
`module/rdpRandR.c`) work out the desktop box again, as the server's own
`update_desktop_dimensions` does (drivers cannot call it), so touches land
where the fingers are.

Frames for a computer that connects
===================================

A computer that connects through RDP gets H.264. The X server converts what
changed on the screen to the encoder's colours (NV12), and xrdp encodes it,
on the device's processor. The change has two parts for it, the same on
32-bit and 64-bit ARM:

- The conversion uses NEON (`module/rdpSimd.c`), with the same result to the
  bit as xorgxrdp's C code, which has a fast version only for x86. A 32-bit
  processor without NEON, which the driver asks for as it starts, keeps the
  C code.
- There are two pictures in shared memory (`module/rdpClientCon.c`), so the X
  server captures the next frame while xrdp encodes the one before; it used
  to wait for it. The frames take turns by their number. xrdp gets the file
  descriptor of the picture with each frame, so Debian's xrdp works with it
  unchanged. It takes one more picture of memory (4 MB for 1920x1080) while a
  computer is connected; without that memory there is one picture, as before.

- Where xrdp's H.264 comes from the device's own encoder (`contrib/h264`,
  while `/run/trixie-h264/ok` is there), that encoder takes a frame in while
  it still encodes the one before, and xrdp sends each frame's picture with
  the next frame. The driver makes up for it (`module/rdpClientCon.c`): the
  areas a frame names for the computer are its own and the frame's before
  (with every encoder, as it costs nothing), and after the last change one
  more frame follows, which names the last frame's areas and brings its
  picture out. For that frame the driver captures only a corner again, 16
  pixels wide, so its picture is the same and nothing is encoded for it.
  Once a connection has had such frames it keeps them, also while the mark
  is away for a moment, as when the app starts `trixie-h264` again.

RemoteFX, which the app's own client falls back to, is as it was.

xrdp waits when the computer has not confirmed its last frames. Its own number
is 2, so a short pause of the Wi-Fi stops the picture. `trixie-xrdp`, which
starts xrdp, sets 8 (`XRDP_GFX_FRAMES_IN_FLIGHT`). On a connection that is
slow all the time the picture can lag by as many frames, a third of a second.
Frames a second from a Rabbit R1 to Windows App on a Mac over a busy Wi-Fi,
with all of a 1920x1080 screen scrolling, the changed driver and the limits in
turn:

| Unconfirmed frames | Frames a second | Longest gap |
| --- | --- | --- |
| 2 | 15 and 20 | 440 and 295 ms |
| 8 | 22 and 22 | 93 and 80 ms |

The driver and the encoder alone, before and after, with FreeRDP and a test X
server without a desktop, with 2 unconfirmed frames. The encoder has a thread
for each core (`threads = 0` in `/etc/xrdp/gfx.toml`, where the image had 2).
Frames a second in a 1920x1080 session with H.264 while a part of the screen
scrolls, with a limit of 24 (the image's is 30):

| What scrolls | Rabbit R1, 64-bit | G-Box Q3, 32-bit |
| --- | --- | --- |
| 1920x1080 | 7 to 18 | 6 to 14 |
| 1280x720 | 9 to 22 | 10 to 20 |
| 960x540 | 12 to 24 | 14 to 23 |
| 480x270 | 14 to 21 | 18 to 22 |

The image has the changed driver: `to-initd.sh` (`contrib/image`) installs
the packages in `contrib/image/arm64/` and `contrib/image/armhf/`
(`usr/local/share/trixie/xrdp`: xrdp and the changed xorgxrdp) as the image
is cut, and holds their versions as below. Those packages are made with

    sudo trixie-xrdp-build [--keep]

in a Debian trixie container of each architecture (on another computer,
emulated, with podman's `--arch arm64` and `--arch arm --variant v7`), then
copied there with the xrdp package it installed (`apt-get download
xrdp=VERSION`); make them again after a change to the driver.
`/usr/local/bin/trixie-xrdp-build`, which the app
installs and which carries the change, builds the newest xorgxrdp the
container's apt sources have (trixie-backports) with it, in the container,
with Debian's packaging, as version `VERSION+trixie3`, and installs it with
the newest xrdp. It keeps the package in `/var/local/trixie-xrdp` and writes
`/etc/apt/preferences.d/trixie-xrdp`, whose first line is
`# trixie-xrdp-build`, holding those two versions, so an upgrade does not
replace the driver. Run it again in a container for newer versions. It stops
before it installs anything when the change no longer applies. What it
installs for the build (a compiler, the X server's headers) is removed
afterwards unless `--keep`. xrdp is not restarted, as the session running
the script would end: restart the container from the app. The X server
loads the driver as a session starts. On a phone it takes some minutes.
