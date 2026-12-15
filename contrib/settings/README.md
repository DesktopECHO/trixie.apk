Xfce's Settings window as a list
================================

Xfce's Settings window (`xfce4-settings-manager`) shows its items in a grid:
48 pixel icons, each name wrapped at 128 pixels, in as many columns as fit
the window. That is one column on an upright phone and six on a tablet,
with names on up to three lines where the desktop's text is large. Settings
has no setting for any of it, and GTK's style sheets cannot say it.

`libtrixie-settings.so` makes the window a list:

- three columns on a screen on its side and two on an upright one, sharing
  the list's width, with each name wrapped at what its column leaves it
  beside the icon; an upright screen narrower than 650 pixels has one
  column, each name on one line. It changes as the screen is turned;
- 80 pixel icons, and names at one and a quarter times the desktop's text
  size;
- 20 pixels between one item and the next;
- each category's heading at 1.4 times the text size, with 16 pixels
  between the line under it and the first item;
- the window's own buttons (Help, All Settings, Close) a quarter wider and
  three quarters taller, with text a third larger and a line around each,
  spread evenly across the window;
- no scroll bar, and no room kept for one: the list is scrolled by a drag
  or the wheel, as the desktop's other windows are.

The sizes are the constants at the top of `trixie-settings.c` (see the end of this page). The number of
columns goes by the screen's shape, not the window's width: the columns'
width is the least width the list asks for, so a list that set it from its
own width could not be made narrower again. For the same reason the
scrolled window the list is in lets the window be narrower than the list,
which it is for a moment as a screen is turned upright.

Settings calls `exo_icon_view_set_item_width()` as it makes each category's
view, then `gtk_cell_renderer_pixbuf_new()` and
`gtk_cell_renderer_text_new()` for the view's icon and name. The library
has functions of those three names. `/usr/local/bin/xfce4-settings-manager`,
which comes before `/usr/bin` in the session's `PATH`, starts the real
program with the library in `LD_PRELOAD`, so Settings calls the library's.
They do what the real ones do and note the view and its two renderers; once
Settings has finished its window, the library sets the list's sizes through
their properties. No package's file is changed. A later xfce4-settings that
makes its views another way gets its own window back.

The library takes its name out of `LD_PRELOAD` as it is loaded, so the
programs Settings starts do not load it. A program started with the full
path `/usr/bin/xfce4-settings-manager` gets the grid.

The init component (`app/src/main/assets/env/include/init/deploy.sh`) puts
the starter in the container at every start.

It is built without a C library (`-nostdlib`); what it calls comes from the
GLib, GObject, GTK and C libraries Settings has loaded.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-settings.c`,
with the lists of what the library takes (`trixie-settings.needs`) and gives
(`trixie-settings.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/image/tools/build-libs.sh` in Debian trixie containers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`libtrixie-settings.so.source` holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build settings` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`. It builds it
with Debian's gcc, checks that it links no library and takes and gives
what the lists say, and installs it in `/usr/local/lib` (gcc is installed
for the build and removed again, unless `--keep`).
