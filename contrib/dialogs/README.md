# libtrixie-dialogs.so

A GTK module that keeps a GTK 3 program's dialog from being drawn until the
session has it where it stays.

Xfce's window manager opens a dialog in the middle of the screen. The
session's rule for dialogs (`fit_dialogs.lua` of devilspie2, see
`contrib/image/README.md`) then moves a small one to the top of the
screen, clear of Android's keyboard, and maximizes a large one. The rule hears of a window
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

A dialog to open or save a file (`GtkFileChooser`) also loses, as it is
made, the labels of the controls a program adds below the files: the text
editor's "Character Encoding:" and "Line Ending:" made its dialogs wider
than an upright phone, with Save and Open off the screen. A label that
names another control is hidden and its text becomes that control's
tooltip; a label inside the control it names, as a check box's own text,
stays. A program that lets the dialog open files elsewhere than on this
computer (as the text editor does) has an Other Locations page in it,
hidden until chosen, whose "Connect to Server" row made the whole dialog as
wide; that row's label goes the same way, and the dialog is as wide as the
page it shows.

File dialogs are also made for a finger: the module gives them a style
(at the priority of a program's own, so the user's `gtk.css` still wins)
with names of files and places a quarter larger, more room between their
rows, and higher buttons. In a dialog to open a file, one tap opens a folder
or a file; a dialog to save keeps two, as one tap on a file would save over
it.

The same style, which every GTK 3 program gets as its first widget is made,
has the names of a menu bar (File, Edit, View...) a fifth larger, and those
of every menu (the bar's, their submenus, those a right click opens, and
those a button opens, as gedit's, which GTK builds as a popover of buttons)
a fifth larger again, with 8 pixels above and below each and 12 beside. The
menu bar's names have room for their size (half their height above and below,
four fifths beside), which makes the bar as high as Qt's and puts its names
where Qt's are. GTK gives a menu the size of the name it opens from, so each
submenu was a fifth larger than the menu before it: every menu starts from
the theme's font. A menu taller than the screen scrolls by arrows at its top and foot, twice as large as the
theme's. GTK draws them in the menu's own window, which takes no clicks, so
a click on one went to the window around the menu, as a click outside it,
and closed the menu: a mouse scrolls by resting on an arrow, a finger taps
it. The module has each menu's window take clicks as it shows, so a tap on
an arrow leaves the pointer resting there, and the menu scrolls to that end.
Menus have the colours of Qt's (`trixie-adw.qss` in the image): darker than
the theme's popovers, the name under the pointer a little lighter, and faint
lines between groups. A status bar (Thunar's count of files and free space)
has its text a fifth larger, with 2 pixels above and below it, and has the colour of the side pane;
Thunar's has its text at the right end.

GTK sizes the column of dates for its theme's text, so with larger text a
long date wrapped and made its row higher than the others: the module keeps
dates on one line, in a column as wide as a long date. The places beside the
files shorten their names with "…" where they do not fit, and the divider
between places and files is moved to where every place's name but the last
(Other Locations) shows in full, at most 40% of the way across; when GTK
moves it back (as a folder's name is typed), the module moves it again.
Its text fields (the folder's name as it is typed, the search) ask for room
for 10 letters and grow into what there is: the one for a folder's name
asked for more, and made the dialog wider than an upright phone as it
showed, which took away its being maximized.

In the panel (`xfce4-panel`) the module has a program's new window
transparent too, until it is open. A program that is slow to draw its first
picture puts `_TRIXIE_UNDRAWN` (a cardinal) on its window before it shows
it, and deletes it once it has drawn: the window is transparent until then,
and the menu, which is open while no program's window is, stays
(`trixie-text-focus`). Resources does.

In the menu (the panel's `wrapper-2.0`) it keeps a program from starting twice: an entry
chosen while what it started has no window yet does nothing. A start that
is announced (`StartupNotify=true`) is over as `trixie-text-focus` says so;
one that is not, as any window opens, or after 6 seconds.

Where the package `whiskermenu-pi` (`contrib/phi`) is installed, it also loads
its library in the menu's process, which adds a button for Pi-hole after the
menu's categories. Its page takes the place of the programs: a switch and
pauses for the blocking, the totals, the last 24 hours, and the latest
queries. This device's Pi-hole needs no password there: `phi-pihole`, run by
sudo, logs in as the `pihole` command does. It is for Pi-hole 6.

The menu's program icons and names are drawn from pictures kept in the X
server after they were first drawn; Whisker loads each icon's file and lays
out each name again every time the list is drawn, which made scrolling slow.
They are made again when the icon theme or the style changes.

A list (Thunar's file list, a file dialog's) draws only the rows that come
into view as it scrolls; GTK otherwise drew every row again for each frame.

## Building

It links no C library: what it calls comes from the GLib, GObject, GTK and
C libraries the program has loaded.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-dialogs.c`,
with the lists of what the library takes (`trixie-dialogs.needs`) and gives
(`trixie-dialogs.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/libs/build.sh` with Debian's cross compilers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`trixie-dialogs.built` beside them holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build dialogs` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`. It builds it
with Debian's gcc, checks that it links no library and takes and gives
what the lists say, and installs it in `/usr/local/lib` (gcc is installed
for the build and removed again, unless `--keep`).
