local name = string.lower(get_application_name() or "")
if (get_window_type() == "WINDOW_TYPE_NORMAL"
    and not string.match(name, "chromium")
    and not string.match(name, "xfce4%-settings%-manager")) then
    maximize()
end
