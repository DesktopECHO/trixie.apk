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
        -- keyboard. The window manager has just put it in the middle of the
        -- screen, so it is moved here, at once, and is not drawn until it
        -- is there (where the window manager draws windows through its
        -- compositor). A GTK 3 program's dialog is not drawn from before
        -- it is shown (libtrixie-dialogs.so).
        -- trixie-place-window looks again until the dialog has settled.
        set_window_opacity(0)
        -- The window manager takes the place asked for as the window's
        -- own and adds its frame to that once more, so the frame's left and
        -- top are taken off. This devilspie2 does not tell them.
        local left, top = 0, 0
        local xprop = io.popen("xprop -id " .. get_window_xid() ..
                               " _NET_FRAME_EXTENTS 2>/dev/null")
        if xprop then
            local l, t = string.match(xprop:read("*a") or "", "= (%d+), %d+, (%d+), %d+")
            xprop:close()
            left, top = tonumber(l) or 0, tonumber(t) or 0
        end
        set_window_position(math.floor((screen_width - width) / 2) - left,
                            math.floor((screen_height - height) * 15 / 100) - top)
        -- Drawn again, now that it is there. trixie-place-window does the
        -- same, should this not have.
        set_window_opacity(1)
        os.execute("/usr/local/bin/trixie-place-window --raised " .. get_window_xid() ..
                   " >/dev/null 2>&1 &")
    end
end
