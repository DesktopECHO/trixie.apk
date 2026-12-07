local name = string.lower(get_application_name() or "")
if (get_window_type() == "WINDOW_TYPE_NORMAL"
    and not string.match(name, "chromium")
    and not string.match(name, "xfce4%-settings%-manager")) then
    if string.lower(get_class_instance_name() or "") == "pavucontrol" then
        -- Volume Control is as high as its content needs, and the window
        -- manager does not maximize it (libtrixie-dialogs.so, which also
        -- keeps it from being drawn until it has that height): it goes
        -- across the desktop at its top instead. trixie-fit-window puts it
        -- there again as the screen turns. In landscape it keeps its
        -- portrait width, the screen's shorter side.
        local left, right, top = 0, 0, 0
        local xprop = io.popen("xprop -id " .. get_window_xid() ..
                               " _NET_FRAME_EXTENTS 2>/dev/null; xprop -root _NET_WORKAREA 2>/dev/null")
        local screen_w, screen_h = get_screen_geometry()
        local area_x, area_y, area_w = 0, 0, screen_w
        if xprop then
            local text = xprop:read("*a") or ""
            xprop:close()
            local l, r, t = string.match(text, "_NET_FRAME_EXTENTS%(CARDINAL%) = (%d+), (%d+), (%d+)")
            left, right, top = tonumber(l) or 0, tonumber(r) or 0, tonumber(t) or 0
            local ax, ay, aw = string.match(text, "_NET_WORKAREA%(CARDINAL%) = (%d+), (%d+), (%d+)")
            area_x, area_y, area_w = tonumber(ax) or 0, tonumber(ay) or 0, tonumber(aw) or area_w
        end
        area_w = math.min(area_w, screen_w, screen_h or screen_w)
        os.execute("wmctrl -i -r " .. get_window_xid() .. " -e 0," .. area_x .. "," .. area_y ..
                   "," .. (area_w - left - right) .. ",-1 >/dev/null 2>&1")
    else
        maximize()
    end
end
