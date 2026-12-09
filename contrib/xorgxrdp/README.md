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
with Debian's packaging, as version `VERSION+trixie1`, and installs it with
the newest xrdp. It keeps the package in `/var/local/trixie-xrdp` and writes
`/etc/apt/preferences.d/trixie-xrdp`, whose first line is
`# trixie-xrdp-build`, holding those two versions, so an upgrade does not
replace the driver. Run it again in a container for newer versions. It stops
before it installs anything when the change no longer applies. What it
installs for the build (a compiler, the X server's headers) is removed
afterwards unless `--keep`. xrdp is not restarted, as the session running
the script would end: restart the container from the app. The X server
loads the driver as a session starts. On a phone it takes some minutes.
