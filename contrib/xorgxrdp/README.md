Scrolling in small parts
========================

xrdp hands a session's mouse wheel to the X server as smooth scrolling, in
RDP's units: 120 a step of the wheel. xorgxrdp's mouse driver
(`xrdpmouse_drv.so`) divides each turn by 10 and rounds it to a whole number,
at least 1, so the smallest turn it passes on is a tenth of a step: in
Chromium, about 24 pixels of the page on a phone. A finger dragged on the
desktop (One-Finger Scrolling, two fingers) turns the wheel as it moves, so
the page moved in jumps of that size, every other frame when the finger was
slow.

Trixie.apk's change keeps the division and leaves out the rounding: the driver
passes the turn to the X server as a fraction, which X takes. The app's
client then turns the wheel in single units, and programs that scroll
smoothly (Chromium, GTK, Qt) move a pixel or two at a time. A step of a
computer's mouse wheel, 120, scrolls as far as before; a trackpad's small
turns, which were rounded up to tenths, now scroll as far as they are.

The image has the changed driver: `to-initd.sh` (`contrib/image`) runs

    sudo trixie-xrdp-build [--keep]

as the image is cut. `/usr/local/bin/trixie-xrdp-build`, which the app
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
