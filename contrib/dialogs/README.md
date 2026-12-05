# libtrixie-dialogs.so

A GTK module that keeps a GTK 3 program's dialog from being drawn until the
session has it where it stays.

Xfce's window manager opens a dialog in the middle of the screen. The
session's rule for dialogs (`fit_dialogs.lua` of devilspie2, see
`contrib/image/README.md`) then moves a small one high up, clear of
Android's keyboard, and maximizes a large one. The rule hears of a window
only once it is on the screen, so a dialog was seen where it opened for a
moment before it jumped.

`startwm.sh` names the module in `GTK_MODULES`, so every GTK 3 program in
the session loads it. As a program makes a dialog's window, before the
window is shown, the module has it fully transparent
(`_NET_WM_WINDOW_OPACITY`). The rule takes that off once it has moved a small
dialog, and `trixie-fit-dialog` once it has maximized a large one. If
neither does, the module takes it off itself 0.35 seconds after the dialog
was shown.

Where the window manager does not draw through its compositor, the property
does nothing and a dialog is seen to move as before. Programs of other
toolkits do not load the module; the rule has their dialogs transparent as
soon as it hears of them.

The app installs it from
`app/src/main/assets/env/include/init/files/{armv7,arm64}/usr/local/lib` at
each start of the container.

## Building

    contrib/dialogs/build.sh NDK

It links no C library; the script checks what it takes and gives.
