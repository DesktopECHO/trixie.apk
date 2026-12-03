-- A dialog to open or save a file is fitted to the screen, as programs'
-- windows are (maximize_all.lua): GTK opens it at the size it had last, which
-- can be far wider than an upright phone (1863 pixels on a 720 pixel screen),
-- with its buttons and half its list off the screen. So is any other dialog
-- that is larger than the screen, and Settings (xfce4-settings-manager),
-- whose window is a dialog: it fills the screen from the top as programs'
-- windows do, whatever size it had when it was last closed. GTK sizes the
-- dialog again once it is on the screen, so trixie-fit-dialog does it, in
-- the background, and looks again until the dialog has settled.
if get_window_type() == "WINDOW_TYPE_DIALOG" then
    local role = string.lower(get_window_role() or "")
    local name = string.lower(get_application_name() or "")
    local x, y, width, height = get_window_geometry()
    local screen_width, screen_height = get_screen_geometry()
    if (string.match(role, "filechooser")
        or string.match(name, "xfce4%-settings%-manager")
        or width > screen_width or height > screen_height) then
        os.execute("/usr/local/bin/trixie-fit-dialog " .. get_window_xid() .. " >/dev/null 2>&1 &")
    else
        -- Any other dialog, as a font chooser or Thunar's Rename, keeps its
        -- size, centred across the screen and high up, clear of Android's
        -- keyboard.
        os.execute("/usr/local/bin/trixie-place-window --raised " .. get_window_xid() ..
                   " >/dev/null 2>&1 &")
    end
end
