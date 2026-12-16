#!/bin/sh
# xrdp runs this in the desktop session, as its user, each time a client
# takes it: the app's own, or another computer's. trixie-screen-fit, which
# waits for this property, then scales the desktop for that client's screen.
xprop -root -f _TRIXIE_CLIENT 32c -set _TRIXIE_CLIENT 1 2>/dev/null
exit 0
