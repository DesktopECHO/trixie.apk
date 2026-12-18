Every program that asks for the clipboard gets an answer
========================================================

Android's clipboard is the desktop's through xrdp: `xrdp-chansrv` takes the X
selection over right after a program copies something, hands the text to
Android, and asks Android for it each time a program wants it. While it waits
for Android it keeps the request in one variable
(`g_saved_selection_req_event`, sesman/chansrv/clipboard.c). A second request
in that time took its place: Android's two answers both went to the second
program, and the first program never had one.

A desktop has several programs that ask as soon as something is copied.
Chromium asks before it opens its address bar's right-click menu, for "Paste
and go to", and waits with the menu. When its request was the one lost, that
menu did not open again for as long as Chromium ran. Copy and paste elsewhere
could fail the same way, less often.

`libtrixie-clip.so` gives xrdp-chansrv one request at a time. It has functions
named `XNextEvent()`, with which xrdp-chansrv reads the X server's events, and
`XSendEvent()`, with which it answers, and both call libX11's. A request that
comes while another waits is kept, up to 32, and sent to xrdp-chansrv again
once that one is answered. One that has no answer after three seconds is
refused as the next one comes.

sesman's `[SessionVariables]` (`/etc/xrdp/sesman.ini`) are the only way to
xrdp-chansrv's environment. The app puts `LD_PRELOAD` there at a start, where
the file has none (`init_session_preload`). The session's other programs get
it too, so the library takes the variable out of the environment as it loads,
and the programs they start do not have it.

The app brings the library built (`contrib/libs/build.sh`), from
`/usr/local/src/trixie/trixie-clip.c`, so a container has it without a new
image.
