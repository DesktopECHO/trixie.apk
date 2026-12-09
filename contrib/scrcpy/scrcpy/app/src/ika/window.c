#include "window.h"

#include <dlfcn.h>
#include <errno.h>
#include <limits.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "events.h"
#include "util/log.h"

// At display content scale 1, scaled on HiDPI displays
#define SC_WINDOW_MIN_WIDTH 360
#define SC_WINDOW_MIN_HEIGHT 540
// The invisible margin around a borderless window, which holds its resize
// edges, in window coordinates
#define SC_WINDOW_MARGIN 4
// The resize edges inside the content on WSLg, where they are the only ones
// within reach, in window coordinates
#define SC_WINDOW_WSLG_EDGE 8
// How far a corner resize extends along the edges, beyond the margin
#define SC_WINDOW_CORNER_EXTENT 16
// The drag area: a fraction of the display size, fixed when the window resizes
#define SC_WINDOW_CORNER_WIDTH_RATIO 0.05f
#define SC_WINDOW_CORNER_HEIGHT_RATIO 0.025f
// In fullscreen, where a click there leaves fullscreen, a strip along the top
// edge that leaves the status bar to the device
#define SC_WINDOW_CORNER_FULLSCREEN_HEIGHT_RATIO 0.01f
#define SC_WINDOW_CLICK_DELAY SC_TICK_FROM_MS(220)
#define SC_WINDOW_CLICK_MOVE_TOLERANCE 8.0f
#define SC_WINDOW_BORDER 2
// Until the background color of the content is known
#define SC_WINDOW_BORDER_GRAY 0x33
// Percentage of the way from the background color to white (dark background)
// or black (light background)
#define SC_WINDOW_BORDER_CONTRAST 18

// xdg_surface.set_window_geometry, see xdg-shell.xml
#define SC_XDG_SURFACE_SET_WINDOW_GEOMETRY 3

static float
sc_ika_window_get_content_scale(SDL_Window *window) {
    SDL_DisplayID display = SDL_GetDisplayForWindow(window);
    float scale = display ? SDL_GetDisplayContentScale(display) : 0;
    return scale > 0 ? scale : 1;
}

static float
sc_ika_window_get_pixel_density(SDL_Window *window) {
    float density = SDL_GetWindowPixelDensity(window);
    return density > 0 ? density : 1;
}

static bool
sc_ika_window_is_constrained(SDL_Window *window) {
    return SDL_GetWindowFlags(window) & (SDL_WINDOW_FULLSCREEN
                                       | SDL_WINDOW_MAXIMIZED);
}


// WSLg draws the shadow and the title bar of a decorated Wayland window as
// surfaces of its own. When the window is maximized, it unmaps the shadow
// but leaves it on screen, at the old size and position, over the window
// (microsoft/wslg#914, #1521). Switching the decorations off and on again
// makes it destroy them and draw fresh ones. It builds the frame for the
// state of the moment (a maximized window gets no resize borders), so this
// runs on restore too, and the state is put back if the switch changes it.
//
// The switch destroys the title bar surface. If the pointer is on it (as
// after a click on maximize), the compositor's leave event names no surface,
// which libdecor's GTK plugin ignores: the new title bar keeps the button
// highlighted until the pointer crosses it again. So the refresh waits until
// the pointer is in the content; libdecor has had a proper leave by then.
void
sc_ika_window_refresh_wslg_decorations(struct sc_ika_window *iw) {
    SDL_WindowFlags flags = SDL_GetWindowFlags(iw->window);
    if ((flags & (SDL_WINDOW_BORDERLESS | SDL_WINDOW_FULLSCREEN))
            || !sc_ika_window_is_wslg()) {
        iw->wslg_refresh_pending = false;
        return;
    }
    const char *driver = SDL_GetCurrentVideoDriver();
    if (!driver || strcmp(driver, "wayland")) {
        iw->wslg_refresh_pending = false;
        return;
    }
    if (SDL_GetMouseFocus() != iw->window) {
        // On the decorations (or outside the window): see
        // sc_ika_window_handle_event()
        iw->wslg_refresh_pending = true;
        return;
    }
    iw->wslg_refresh_pending = false;
    // The compositor may answer with another state change: once is enough
    sc_tick now = sc_tick_now();
    if (iw->wslg_refresh_tick
            && now - iw->wslg_refresh_tick < SC_TICK_FROM_SEC(1)) {
        return;
    }
    iw->wslg_refresh_tick = now;
    bool maximized = flags & SDL_WINDOW_MAXIMIZED;
    if (!SDL_SetWindowBordered(iw->window, false)
            || !SDL_SetWindowBordered(iw->window, true)) {
        LOGW("Could not refresh the window decorations: %s", SDL_GetError());
        return;
    }
    if (flags & SDL_WINDOW_RESIZABLE) {
        SDL_SetWindowResizable(iw->window, true);
    }
    SDL_SyncWindow(iw->window);
    bool now_maximized = SDL_GetWindowFlags(iw->window) & SDL_WINDOW_MAXIMIZED;
    if (maximized && !now_maximized) {
        LOGD("WSLg restored the window on decoration refresh, maximizing again");
        SDL_MaximizeWindow(iw->window);
    } else if (!maximized && now_maximized) {
        LOGD("WSLg maximized the window on decoration refresh, restoring");
        SDL_RestoreWindow(iw->window);
    }
}

// Whether the windows are shown by WSLg (RAIL on a Windows desktop)
bool
sc_ika_window_is_wslg(void) {
    return getenv("WSL_DISTRO_NAME") || !access("/mnt/wslg", F_OK);
}

static enum sc_ika_window_margin_backend
sc_ika_window_get_margin_backend(bool borderless) {
    const char *driver = SDL_GetCurrentVideoDriver();
    if (!borderless || !driver) {
        return SC_IKA_WINDOW_MARGIN_NONE;
    }
    if (!strcmp(driver, "wayland")) {
        // WSLg shows a window as a Windows window covering only its xdg
        // window geometry: a margin outside it gets no pointer events, so the
        // resize edges would be out of reach. Keep them inside the content.
        return sc_ika_window_is_wslg() ? SC_IKA_WINDOW_MARGIN_NONE
                                       : SC_IKA_WINDOW_MARGIN_WAYLAND;
    }
    if (!strcmp(driver, "x11")) {
        return SC_IKA_WINDOW_MARGIN_X11;
    }
    return SC_IKA_WINDOW_MARGIN_NONE;
}

SDL_WindowFlags
sc_ika_window_get_creation_flags(bool borderless, bool fullscreen) {
    // The margin is transparent. A window that starts fullscreen does without
    // it (the resize edges are then inside the content once it leaves
    // fullscreen): an opaque surface is what lets the compositor scan a
    // fullscreen window out directly, without compositing it.
    if (fullscreen) {
        return 0;
    }
    // Trixie.apk: a window with its own title bar has no margin
    const char *bar = getenv("IKA_TITLE_BAR");
    if (bar && *bar) {
        return 0;
    }
    return sc_ika_window_get_margin_backend(borderless)
                != SC_IKA_WINDOW_MARGIN_NONE ? SDL_WINDOW_TRANSPARENT : 0;
}

// Whether (x, y), in window coordinates, is in the drag area (relative to the
// content)
static bool
sc_ika_window_is_in_corner(struct sc_ika_window *iw, float x, float y) {
    if (iw->bar) {
        // The title bar moves and restores the window
        return false;
    }
    SDL_Rect bounds = {0};
    SDL_DisplayID display = SDL_GetDisplayForWindow(iw->window);
    if (!display || !SDL_GetDisplayBounds(display, &bounds)) {
        return false;
    }
    x -= iw->margin;
    y -= iw->margin;
    float w = bounds.w * SC_WINDOW_CORNER_WIDTH_RATIO;
    bool fullscreen = SDL_GetWindowFlags(iw->window) & SDL_WINDOW_FULLSCREEN;
    float h = bounds.h * (fullscreen ? SC_WINDOW_CORNER_FULLSCREEN_HEIGHT_RATIO
                                     : SC_WINDOW_CORNER_HEIGHT_RATIO);
    // Not the outermost content pixel, next to the resize edges
    return x >= 1 && y >= 1 && x < 1 + w && y < 1 + h;
}

static bool
sc_ika_window_is_in_content(struct sc_ika_window *iw, float x, float y) {
    int w, h;
    if ((!iw->margin && !iw->bar) || !SDL_GetWindowSize(iw->window, &w, &h)) {
        return true;
    }
    int m = iw->margin;
    return x >= m && y >= m + iw->bar && x < w - m && y < h - m;
}

// The title bar's button at (x, y), in window coordinates
static enum sc_ika_titlebar_button
sc_ika_window_titlebar_button_at(struct sc_ika_window *iw, float x, float y) {
    int w, h;
    if (!iw->bar || !SDL_GetWindowSizeInPixels(iw->window, &w, &h)) {
        return SC_IKA_TITLEBAR_NONE;
    }
    float density = sc_ika_window_get_pixel_density(iw->window);
    return sc_ika_titlebar_button_at(&iw->titlebar, w, x * density,
                                     y * density);
}

static SDL_HitTestResult SDLCALL
sc_ika_window_hit_test(SDL_Window *window, const SDL_Point *area, void *data) {
    struct sc_ika_window *iw = data;

    SDL_WindowFlags flags = SDL_GetWindowFlags(window);
    bool borderless = flags & SDL_WINDOW_BORDERLESS;

    // Trixie.apk: the title bar is the window's own: it moves the window
    // itself (sc_ika_window_titlebar_event()), rather than ask the window
    // manager to, which fails when the pointer moves before the window
    // manager has taken it (a finger)
    bool in_bar = iw->bar && area->y >= 0 && area->y < iw->bar
               && !(flags & SDL_WINDOW_FULLSCREEN);
    if (in_bar && (flags & SDL_WINDOW_MAXIMIZED)) {
        return SDL_HITTEST_NORMAL;
    }

    // WSLg shows the shadow of a decorated window, which holds libdecor's
    // resize edges, as a Windows window of its own and passes its clicks to
    // the content: there the content has resize edges too
    if ((!borderless && !iw->wslg)
            || (flags & (SDL_WINDOW_FULLSCREEN | SDL_WINDOW_MAXIMIZED))) {
        return SDL_HITTEST_NORMAL;
    }

    int w, h;
    if (!SDL_GetWindowSize(window, &w, &h)) {
        return SDL_HITTEST_NORMAL;
    }

    // Without a margin, the resize edges are inside the content
    int edge = iw->margin ? iw->margin
             : iw->wslg ? SC_WINDOW_WSLG_EDGE : SC_WINDOW_MARGIN;
    int corner = edge + SC_WINDOW_CORNER_EXTENT;
    // Trixie.apk: as wide as the window manager's borders, with its corners
    if (iw->bar) {
        float density = sc_ika_window_get_pixel_density(window);
        if (iw->titlebar.edge_px) {
            edge = MAX((int) (iw->titlebar.edge_px / density + 0.5f), 1);
        }
        corner = iw->titlebar.corner_px
               ? MAX((int) (iw->titlebar.corner_px / density + 0.5f), edge)
               : edge + SC_WINDOW_CORNER_EXTENT;
    }
    bool left = area->x < edge;
    bool right = area->x >= w - edge;
    bool top = area->y < edge;
    bool bottom = area->y >= h - edge;
    bool near_left = area->x < corner;
    bool near_right = area->x >= w - corner;
    bool near_top = area->y < corner;
    bool near_bottom = area->y >= h - corner;

    bool resizable = flags & SDL_WINDOW_RESIZABLE;
    // Trixie.apk: the bottom corners are squares, as the window manager's
    if (resizable && iw->bar && near_bottom) {
        if (near_left) {
            return SDL_HITTEST_RESIZE_BOTTOMLEFT;
        }
        if (near_right) {
            return SDL_HITTEST_RESIZE_BOTTOMRIGHT;
        }
    }
    if (resizable) {
        if ((top && near_left) || (left && near_top)) {
            return SDL_HITTEST_RESIZE_TOPLEFT;
        }
        if ((top && near_right) || (right && near_top)) {
            return SDL_HITTEST_RESIZE_TOPRIGHT;
        }
        if ((bottom && near_left) || (left && near_bottom)) {
            return SDL_HITTEST_RESIZE_BOTTOMLEFT;
        }
        if ((bottom && near_right) || (right && near_bottom)) {
            return SDL_HITTEST_RESIZE_BOTTOMRIGHT;
        }
    }

    // The title bar, below its top edge (which resizes)
    if (in_bar && !(resizable && top)) {
        return SDL_HITTEST_NORMAL;
    }

    // Without decorations, the window is moved from the top-left corner of its
    // content (before the top and left edges without a margin, so that a drag
    // starts immediately)
    if (borderless && sc_ika_window_is_in_corner(iw, area->x, area->y)) {
        return SDL_HITTEST_DRAGGABLE;
    }

    if (resizable) {
        if (top) {
            return SDL_HITTEST_RESIZE_TOP;
        }
        if (bottom) {
            return SDL_HITTEST_RESIZE_BOTTOM;
        }
        if (left) {
            return SDL_HITTEST_RESIZE_LEFT;
        }
        if (right) {
            return SDL_HITTEST_RESIZE_RIGHT;
        }
    }

    return SDL_HITTEST_NORMAL;
}

// Tell the Wayland compositor which part of the surface is the window
static void
sc_ika_window_set_wayland_geometry(struct sc_ika_window *iw, int x, int y,
                                   int w, int h) {
    SDL_PropertiesID props = SDL_GetWindowProperties(iw->window);
    void *xdg_surface =
        SDL_GetPointerProperty(props, SDL_PROP_WINDOW_WAYLAND_XDG_SURFACE_POINTER,
                               NULL);
    if (!xdg_surface || !iw->wayland || w <= 0 || h <= 0) {
        return;
    }

    typedef void *(*marshal_flags_fn)(void *, uint32_t, const void *, uint32_t,
                                      uint32_t, ...);
    typedef uint32_t (*get_version_fn)(void *);
    typedef void (*marshal_fn)(void *, uint32_t, ...);
    marshal_flags_fn marshal_flags =
        (marshal_flags_fn) dlsym(iw->wayland, "wl_proxy_marshal_flags");
    get_version_fn get_version =
        (get_version_fn) dlsym(iw->wayland, "wl_proxy_get_version");
    if (marshal_flags && get_version) {
        marshal_flags(xdg_surface, SC_XDG_SURFACE_SET_WINDOW_GEOMETRY, NULL,
                      get_version(xdg_surface), 0, (int32_t) x, (int32_t) y,
                      (int32_t) w, (int32_t) h);
        return;
    }

    // libwayland-client < 1.20
    marshal_fn marshal = (marshal_fn) dlsym(iw->wayland, "wl_proxy_marshal");
    if (marshal) {
        marshal(xdg_surface, SC_XDG_SURFACE_SET_WINDOW_GEOMETRY, (int32_t) x,
                (int32_t) y, (int32_t) w, (int32_t) h);
    }
}

// Call fn on the X11 display and window, with libX11 already loaded by SDL (so
// that scrcpy does not link it)
static void
sc_ika_window_with_x11(SDL_Window *window,
                       void (*fn)(void *x11, void *display,
                                  unsigned long xwindow, void *userdata),
                       void *userdata) {
    SDL_PropertiesID props = SDL_GetWindowProperties(window);
    void *display =
        SDL_GetPointerProperty(props, SDL_PROP_WINDOW_X11_DISPLAY_POINTER,
                               NULL);
    Sint64 xwindow =
        SDL_GetNumberProperty(props, SDL_PROP_WINDOW_X11_WINDOW_NUMBER, 0);
    if (!display || !xwindow) {
        return;
    }

    void *x11 = dlopen("libX11.so.6", RTLD_LAZY | RTLD_NOLOAD);
    if (!x11) {
        return;
    }
    fn(x11, display, (unsigned long) xwindow, userdata);
    dlclose(x11);
}

typedef unsigned long (*sc_x_intern_atom_fn)(void *, const char *, int);
typedef int (*sc_x_change_property_fn)(void *, unsigned long, unsigned long,
                                       unsigned long, int, int,
                                       const unsigned char *, int);
typedef int (*sc_x_flush_fn)(void *);

// Xlib's XClientMessageEvent, in an XEvent's room (24 longs)
union sc_x_client_message {
    struct {
        int type;
        unsigned long serial;
        int send_event;
        void *display;
        unsigned long window;
        unsigned long message_type;
        int format;
        long l[5];
    } xclient;
    long pad[24];
};
typedef int (*sc_x_send_event_fn)(void *, unsigned long, int, long,
                                  union sc_x_client_message *);
typedef unsigned long (*sc_x_default_root_window_fn)(void *);

// Trixie.apk: SDL keeps whether a window was maximized as it was minimized
// (unmapped), and maximizes it again as it is shown, from that alone: a
// window the window manager took out of being maximized meanwhile, as
// trixie-text-focus does to keep its size while the keyboard's room goes, was
// maximized again as it came back, before the keyboard's room was kept again,
// to the whole desktop for a moment, and the device's display resized to
// that and back. SDL hears of the change but keeps the old state, so while
// the window is hidden, what the window manager says it is (_NET_WM_STATE) is
// what SDL keeps: SDL_MaximizeWindow() and SDL_RestoreWindow() only note it
// for a hidden window.
#define SC_X_PROPERTY_NOTIFY 28

// Xlib's XPropertyEvent, in an XEvent's room (24 longs)
union sc_x_property_event {
    struct {
        int type;
        unsigned long serial;
        int send_event;
        void *display;
        unsigned long window;
        unsigned long atom;
        unsigned long time;
        int state;
    } xproperty;
    long pad[24];
};

typedef int (*sc_x_get_window_property_fn)(void *, unsigned long,
                                           unsigned long, long, long, int,
                                           unsigned long, unsigned long *,
                                           int *, unsigned long *,
                                           unsigned long *, unsigned char **);
typedef int (*sc_x_free_fn)(void *);

// Trixie.apk: smooth scrolling. SDL 3.2 reads the wheel on X11 as buttons 4
// to 7 alone, a whole step each, which the X server sends once the smooth
// scrolling it gets (xrdp's, in a finger's small turns) adds up to a step:
// an Android app scrolled a step at a time, in jumps. The X server's smooth
// scrolling comes in XInput2's motion events, as the values of the pointer's
// scroll valuators, which SDL asks for on the window: each change is a wheel
// event of that fraction of a step, and the buttons, once such changes come,
// are dropped.
#define SC_X_GENERIC_EVENT 35
#define SC_X_BUTTON_PRESS 4
#define SC_X_BUTTON_RELEASE 5
#define SC_X_ENTER_NOTIFY 7
#define SC_XI_BUTTON_PRESS 4
#define SC_XI_BUTTON_RELEASE 5
#define SC_XI_MOTION 6
#define SC_XI_VALUATOR_CLASS 2
#define SC_XI_SCROLL_CLASS 3
#define SC_XI_SCROLL_VERTICAL 1
#define SC_XI_SCROLL_HORIZONTAL 2
#define SC_SCROLL_VALUATORS 4
// A change larger than this many steps is the valuator having moved while
// another window had the pointer: it is taken as the new start
#define SC_SCROLL_MAX_STEPS 50
#define SC_X_CONTROL_MASK (1 << 2)

// Xlib's XGenericEventCookie
struct sc_x_cookie {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    int extension;
    int evtype;
    unsigned int cookie;
    void *data;
};

// XInput2's XIDeviceEvent
struct sc_xi_device_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    int extension;
    int evtype;
    unsigned long time;
    int deviceid;
    int sourceid;
    int detail;
    unsigned long root;
    unsigned long event;
    unsigned long child;
    double root_x;
    double root_y;
    double event_x;
    double event_y;
    int flags;
    struct {
        int mask_len;
        unsigned char *mask;
    } buttons;
    struct {
        int mask_len;
        unsigned char *mask;
        double *values;
    } valuators;
    struct {
        int base, latched, locked, effective;
    } mods, group;
};

// Xlib's XButtonEvent (the core one), up to its button
struct sc_x_button_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window;
    unsigned long root;
    unsigned long subwindow;
    unsigned long time;
    int x, y;
    int x_root, y_root;
    unsigned int state;
    unsigned int button;
};

// XInput2's XIDeviceInfo and the classes read from it
struct sc_xi_device_info {
    int deviceid;
    char *name;
    int use;
    int attachment;
    int enabled;
    int num_classes;
    struct sc_xi_any_class **classes;
};
struct sc_xi_any_class {
    int type;
    int sourceid;
};
struct sc_xi_valuator_class {
    int type;
    int sourceid;
    int number;
    unsigned long label;
    double min;
    double max;
    double value;
    int resolution;
    int mode;
};
struct sc_xi_scroll_class {
    int type;
    int sourceid;
    int number;
    int scroll_type;
    double increment;
    int flags;
};
typedef struct sc_xi_device_info *(*sc_xi_query_device_fn)(void *, int, int *);
typedef void (*sc_xi_free_device_info_fn)(struct sc_xi_device_info *);

struct sc_scroll_valuator {
    int number;
    bool vertical;
    double increment;
    double last;
};

static struct sc_ika_window_x11_state {
    SDL_Window *window;
    void *x11;
    unsigned long xwindow;
    unsigned long net_wm_state;
    unsigned long max_vert;
    unsigned long max_horz;
    sc_x_get_window_property_fn get_window_property;
    sc_x_free_fn free;

    // smooth scrolling
    void *xi;
    sc_xi_query_device_fn query_device;
    sc_xi_free_device_info_fn free_device_info;
    int scroll_device; // whose valuators these are, 0 for none read yet
    int scroll_count;
    struct sc_scroll_valuator scroll[SC_SCROLL_VALUATORS];
    bool smooth; // smooth scrolling came: the wheel's buttons are dropped
    bool pinching; // Ctrl and the wheel came: an Android app is pinched
} sc_ika_window_x11_state;

// Read the scroll valuators of DEVICE and where they are now
static void
sc_ika_window_read_scroll_valuators(struct sc_ika_window_x11_state *st,
                                    void *display, int device) {
    st->scroll_device = device;
    st->scroll_count = 0;
    if (!st->query_device) {
        return;
    }
    int count = 0;
    struct sc_xi_device_info *info = st->query_device(display, device, &count);
    if (!info) {
        return;
    }
    for (int d = 0; d < count; ++d) {
        for (int i = 0; i < info[d].num_classes; ++i) {
            const struct sc_xi_any_class *any = info[d].classes[i];
            if (any->type != SC_XI_SCROLL_CLASS
                    || st->scroll_count >= SC_SCROLL_VALUATORS) {
                continue;
            }
            const struct sc_xi_scroll_class *sc = (const void *) any;
            if (sc->increment == 0
                    || (sc->scroll_type != SC_XI_SCROLL_VERTICAL
                        && sc->scroll_type != SC_XI_SCROLL_HORIZONTAL)) {
                continue;
            }
            struct sc_scroll_valuator *v = &st->scroll[st->scroll_count++];
            v->number = sc->number;
            v->vertical = sc->scroll_type == SC_XI_SCROLL_VERTICAL;
            v->increment = sc->increment;
            v->last = 0;
            for (int j = 0; j < info[d].num_classes; ++j) {
                const struct sc_xi_valuator_class *vc =
                    (const void *) info[d].classes[j];
                if (vc->type == SC_XI_VALUATOR_CLASS
                        && vc->number == sc->number) {
                    v->last = vc->value;
                }
            }
        }
    }
    st->free_device_info(info);
}

// A smooth scroll in an XInput2 motion event: the wheel turned by its
// fraction of a step
static void
sc_ika_window_smooth_scroll(struct sc_ika_window_x11_state *st,
                            const struct sc_xi_device_event *ev) {
    if (ev->event != st->xwindow) {
        return;
    }
    bool ctrl = ev->mods.effective & SC_X_CONTROL_MASK;
    if (st->pinching && !ctrl) {
        // Ctrl is up: X tells a window the keys held with each move, also
        // without the keyboard's focus (Trixie.apk moves the pointer as a
        // pinch ends)
        st->pinching = false;
        sc_push_event(SC_EVENT_PINCH_END);
    }
    if (ev->sourceid != st->scroll_device) {
        sc_ika_window_read_scroll_valuators(st, ev->display, ev->sourceid);
        // where they are now is the start
        return;
    }
    float x = 0, y = 0;
    const double *value = ev->valuators.values;
    for (int bit = 0; bit < ev->valuators.mask_len * 8; ++bit) {
        if (!(ev->valuators.mask[bit >> 3] & (1 << (bit & 7)))) {
            continue;
        }
        for (int i = 0; i < st->scroll_count; ++i) {
            struct sc_scroll_valuator *v = &st->scroll[i];
            if (v->number != bit) {
                continue;
            }
            double steps = (*value - v->last) / v->increment;
            v->last = *value;
            if (steps > SC_SCROLL_MAX_STEPS || steps < -SC_SCROLL_MAX_STEPS) {
                continue;
            }
            // X's valuators grow down and to the right; SDL's wheel is
            // positive up (away from the user) and to the right
            if (v->vertical) {
                y -= (float) steps;
            } else {
                x += (float) steps;
            }
        }
        ++value;
    }
    if (x == 0 && y == 0) {
        return;
    }
    st->smooth = true;
    if (ctrl) {
        // Ctrl and the wheel zoom, as in a desktop's programs: the app is
        // pinched
        if (y == 0) {
            return;
        }
        st->pinching = true;
        int32_t px = ev->event_x < 0 ? 0 : ev->event_x > 65535 ? 65535
                   : (int32_t) ev->event_x;
        int32_t py = ev->event_y < 0 ? 0 : ev->event_y > 65535 ? 65535
                   : (int32_t) ev->event_y;
        SDL_Event pinch = {0};
        pinch.user.type = SC_EVENT_PINCH;
        pinch.user.code = (Sint32) (y * SC_EVENT_PINCH_SCALE);
        pinch.user.data1 = SC_EVENT_SIZE_PACK(px, py);
        SDL_PushEvent(&pinch);
        return;
    }
    SDL_Event event = {0};
    event.wheel.type = SDL_EVENT_MOUSE_WHEEL;
    event.wheel.windowID = SDL_GetWindowID(st->window);
    event.wheel.x = x;
    event.wheel.y = y;
    event.wheel.direction = SDL_MOUSEWHEEL_NORMAL;
    event.wheel.mouse_x = (float) ev->event_x;
    event.wheel.mouse_y = (float) ev->event_y;
    SDL_PushEvent(&event);
}

// Whether the event is a step of the wheel, as buttons 4 to 7
static bool
sc_ika_window_is_wheel_button(const XEvent *xevent) {
    const struct sc_x_button_event *button = (const void *) xevent;
    if (button->type == SC_X_BUTTON_PRESS || button->type == SC_X_BUTTON_RELEASE) {
        return button->button >= 4 && button->button <= 7;
    }
    const struct sc_x_cookie *cookie = (const void *) xevent;
    if (cookie->type == SC_X_GENERIC_EVENT && cookie->data
            && (cookie->evtype == SC_XI_BUTTON_PRESS
                || cookie->evtype == SC_XI_BUTTON_RELEASE)) {
        const struct sc_xi_device_event *ev = cookie->data;
        return ev->detail >= 4 && ev->detail <= 7;
    }
    return false;
}

static bool SDLCALL
sc_ika_window_x11_event_hook(void *userdata, XEvent *xevent) {
    struct sc_ika_window_x11_state *st = userdata;
    const struct sc_x_cookie *cookie = (const void *) xevent;
    if (cookie->type == SC_X_GENERIC_EVENT && cookie->data
            && cookie->evtype == SC_XI_MOTION && st->xi) {
        sc_ika_window_smooth_scroll(st, cookie->data);
        return true;
    }
    if (st->smooth && sc_ika_window_is_wheel_button(xevent)) {
        return false;
    }
    if (cookie->type == SC_X_ENTER_NOTIFY && st->scroll_device) {
        // the valuators may have moved for another window meanwhile
        sc_ika_window_read_scroll_valuators(st, cookie->display,
                                            st->scroll_device);
        return true;
    }

    const union sc_x_property_event *event = (const void *) xevent;
    if (event->xproperty.type != SC_X_PROPERTY_NOTIFY
            || event->xproperty.window != st->xwindow
            || event->xproperty.atom != st->net_wm_state
            || !(SDL_GetWindowFlags(st->window) & SDL_WINDOW_HIDDEN)) {
        return true;
    }

    unsigned long type, count, after;
    int format;
    unsigned char *data = NULL;
    if (st->get_window_property(event->xproperty.display, st->xwindow,
                                st->net_wm_state, 0, 64, 0, 4 /* XA_ATOM */,
                                &type, &format, &count, &after, &data)
            || !data) {
        return true;
    }
    bool vert = false, horz = false;
    if (format == 32) {
        const unsigned long *atoms = (const unsigned long *) data;
        for (unsigned long i = 0; i < count; ++i) {
            vert |= atoms[i] == st->max_vert;
            horz |= atoms[i] == st->max_horz;
        }
    }
    st->free(data);

    if (vert && horz) {
        SDL_MaximizeWindow(st->window);
    } else {
        SDL_RestoreWindow(st->window);
    }
    return true;
}

static void
sc_ika_window_init_x11_state_cb(void *x11, void *display,
                                unsigned long xwindow, void *userdata) {
    struct sc_ika_window_x11_state *st = userdata;
    sc_x_intern_atom_fn intern_atom =
        (sc_x_intern_atom_fn) dlsym(x11, "XInternAtom");
    st->get_window_property =
        (sc_x_get_window_property_fn) dlsym(x11, "XGetWindowProperty");
    st->free = (sc_x_free_fn) dlsym(x11, "XFree");
    if (!intern_atom || !st->get_window_property || !st->free) {
        return;
    }
    st->net_wm_state = intern_atom(display, "_NET_WM_STATE", 0);
    st->max_vert = intern_atom(display, "_NET_WM_STATE_MAXIMIZED_VERT", 0);
    st->max_horz = intern_atom(display, "_NET_WM_STATE_MAXIMIZED_HORZ", 0);
    st->xwindow = xwindow;
    // kept loaded while the hook may run (SDL loaded it, and keeps it)
    st->x11 = dlopen("libX11.so.6", RTLD_LAZY | RTLD_NOLOAD);

    // XInput2, which SDL loaded too, for smooth scrolling
    st->xi = dlopen("libXi.so.6", RTLD_LAZY | RTLD_NOLOAD);
    if (st->xi) {
        st->query_device =
            (sc_xi_query_device_fn) dlsym(st->xi, "XIQueryDevice");
        st->free_device_info =
            (sc_xi_free_device_info_fn) dlsym(st->xi, "XIFreeDeviceInfo");
        if (!st->query_device || !st->free_device_info) {
            dlclose(st->xi);
            st->xi = NULL;
        }
    }
}

static void
sc_ika_window_follow_x11_state(SDL_Window *window) {
    const char *driver = SDL_GetCurrentVideoDriver();
    struct sc_ika_window_x11_state *st = &sc_ika_window_x11_state;
    if (!driver || strcmp(driver, "x11") || st->window) {
        return;
    }
    sc_ika_window_with_x11(window, sc_ika_window_init_x11_state_cb, st);
    if (!st->x11) {
        return;
    }
    st->window = window;
    SDL_SetX11EventHook(sc_ika_window_x11_event_hook, st);
}

static void
sc_ika_window_unfollow_x11_state(SDL_Window *window) {
    struct sc_ika_window_x11_state *st = &sc_ika_window_x11_state;
    if (st->window != window) {
        return;
    }
    SDL_SetX11EventHook(NULL, NULL);
    if (st->xi) {
        dlclose(st->xi);
    }
    dlclose(st->x11);
    *st = (struct sc_ika_window_x11_state) {0};
}

// Trixie.apk: a request to the window manager about the window, as GTK sends
// from its own title bars
struct sc_ika_window_x11_request {
    const char *atom;
    long data[5];
};

static void
sc_ika_window_send_x11_request_cb(void *x11, void *display,
                                  unsigned long xwindow, void *userdata) {
    const struct sc_ika_window_x11_request *request = userdata;
    sc_x_intern_atom_fn intern_atom =
        (sc_x_intern_atom_fn) dlsym(x11, "XInternAtom");
    sc_x_send_event_fn send_event =
        (sc_x_send_event_fn) dlsym(x11, "XSendEvent");
    sc_x_default_root_window_fn default_root_window =
        (sc_x_default_root_window_fn) dlsym(x11, "XDefaultRootWindow");
    sc_x_flush_fn flush = (sc_x_flush_fn) dlsym(x11, "XFlush");
    if (!intern_atom || !send_event || !default_root_window || !flush) {
        return;
    }

    union sc_x_client_message event = {0};
    event.xclient.type = 33; // ClientMessage
    event.xclient.window = xwindow;
    event.xclient.message_type = intern_atom(display, request->atom, 0);
    event.xclient.format = 32;
    memcpy(event.xclient.l, request->data, sizeof(request->data));
    // SubstructureRedirectMask | SubstructureNotifyMask
    send_event(display, default_root_window(display), 0,
               (1L << 20) | (1L << 19), &event);
    flush(display);
}

// Tell the X11 window manager which part of the window is its frame (as GTK
// does for the shadow of client-side decorations)
static void
sc_ika_window_set_x11_frame_extents_cb(void *x11, void *display,
                                       unsigned long xwindow, void *userdata) {
    long extent = *(const long *) userdata;
    sc_x_intern_atom_fn intern_atom =
        (sc_x_intern_atom_fn) dlsym(x11, "XInternAtom");
    sc_x_change_property_fn change_property =
        (sc_x_change_property_fn) dlsym(x11, "XChangeProperty");
    sc_x_flush_fn flush = (sc_x_flush_fn) dlsym(x11, "XFlush");
    if (!intern_atom || !change_property || !flush) {
        return;
    }

    // left, right, top, bottom; 32-bit data is passed as longs to Xlib
    long extents[4] = {extent, extent, extent, extent};
    unsigned long property = intern_atom(display, "_GTK_FRAME_EXTENTS", 0);
    // XA_CARDINAL (6), PropModeReplace (0)
    change_property(display, xwindow, property, 6, 32, 0,
                    (const unsigned char *) extents, 4);
    flush(display);
}

// Trixie.apk: name the title bar the window draws, by its height in pixels
// (_TRIXIE_TITLE_BAR), so that the desktop knows a finger there drags the
// window (trixie-text-focus answers Trixie.apk's client so)
static void
sc_ika_window_set_x11_title_bar_cb(void *x11, void *display,
                                   unsigned long xwindow, void *userdata) {
    long height = *(const long *) userdata;
    sc_x_intern_atom_fn intern_atom =
        (sc_x_intern_atom_fn) dlsym(x11, "XInternAtom");
    sc_x_change_property_fn change_property =
        (sc_x_change_property_fn) dlsym(x11, "XChangeProperty");
    sc_x_flush_fn flush = (sc_x_flush_fn) dlsym(x11, "XFlush");
    if (!intern_atom || !change_property || !flush) {
        return;
    }

    unsigned long property = intern_atom(display, "_TRIXIE_TITLE_BAR", 0);
    // XA_CARDINAL (6), PropModeReplace (0)
    change_property(display, xwindow, property, 6, 32, 0,
                    (const unsigned char *) &height, 1);
    flush(display);
}

#ifdef __linux__
// On X11, the window manager draws the title bar, and GNOME picks its dark
// variant from the _GTK_THEME_VARIANT property. Take the variant from GTK_THEME
// (for example "Adwaita:dark"), which already reaches the title bar through
// libdecor's GTK plugin on Wayland.
static void
sc_ika_window_set_gtk_theme_variant_cb(void *x11, void *display,
                                       unsigned long xwindow, void *userdata) {
    (void) userdata;
    sc_x_intern_atom_fn intern_atom =
        (sc_x_intern_atom_fn) dlsym(x11, "XInternAtom");
    sc_x_change_property_fn change_property =
        (sc_x_change_property_fn) dlsym(x11, "XChangeProperty");
    sc_x_flush_fn flush = (sc_x_flush_fn) dlsym(x11, "XFlush");
    if (!intern_atom || !change_property || !flush) {
        return;
    }

    static const char dark[] = "dark";
    unsigned long property = intern_atom(display, "_GTK_THEME_VARIANT", 0);
    unsigned long utf8 = intern_atom(display, "UTF8_STRING", 0);
    // 8-bit format, PropModeReplace (0)
    change_property(display, xwindow, property, utf8, 8, 0,
                    (const unsigned char *) dark, sizeof(dark) - 1);
    flush(display);
}

static void
sc_ika_window_apply_gtk_theme_variant(SDL_Window *window) {
    const char *driver = SDL_GetCurrentVideoDriver();
    const char *theme = getenv("GTK_THEME");
    const char *variant = theme ? strrchr(theme, ':') : NULL;
    if (driver && !strcmp(driver, "x11") && variant
            && !strcmp(variant + 1, "dark")) {
        sc_ika_window_with_x11(window, sc_ika_window_set_gtk_theme_variant_cb,
                               NULL);
    }
}
#endif

static void
sc_ika_window_apply_margin(struct sc_ika_window *iw) {
    int w, h;
    if (!SDL_GetWindowSize(iw->window, &w, &h)) {
        return;
    }

    int m = iw->margin;
    if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_WAYLAND) {
        sc_ika_window_set_wayland_geometry(iw, m, m, w - 2 * m, h - 2 * m);
    } else if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_X11) {
        // The X11 frame extents are in pixels
        long extent = m * sc_ika_window_get_pixel_density(iw->window) + 0.5f;
        sc_ika_window_with_x11(iw->window,
                               sc_ika_window_set_x11_frame_extents_cb,
                               &extent);
    }
}

// GTK_STYLE_PROVIDER_PRIORITY_USER, above the theme and gtk.css
#define SC_GTK_STYLE_PROVIDER_PRIORITY_USER 800

// Load the style provider into the GTK that libdecor's GTK plugin loaded, once.
// Return false where there is none.
static bool
sc_ika_window_init_titlebar(struct sc_ika_window *iw) {
    if (iw->titlebar_tried) {
        return iw->titlebar_provider;
    }
    iw->titlebar_tried = true;

    void *gtk = dlopen("libgtk-3.so.0", RTLD_LAZY | RTLD_NOLOAD);
    if (!gtk) {
        return false;
    }
    void *(*css_provider_new)(void) = (void *(*)(void))
        dlsym(gtk, "gtk_css_provider_new");
    void (*add_provider_for_screen)(void *, void *, unsigned) =
        (void (*)(void *, void *, unsigned))
        dlsym(gtk, "gtk_style_context_add_provider_for_screen");
    void *(*screen_get_default)(void) = (void *(*)(void))
        dlsym(gtk, "gdk_screen_get_default");
    iw->gtk_css_provider_load_from_data =
        (bool (*)(void *, const char *, long, void **))
        dlsym(gtk, "gtk_css_provider_load_from_data");
    void *screen = screen_get_default ? screen_get_default() : NULL;
    if (!css_provider_new || !add_provider_for_screen || !screen
            || !iw->gtk_css_provider_load_from_data) {
        // GTK stays loaded by the plugin
        dlclose(gtk);
        return false;
    }

    iw->titlebar_provider = css_provider_new();
    if (iw->titlebar_provider) {
        add_provider_for_screen(screen, iw->titlebar_provider,
                                SC_GTK_STYLE_PROVIDER_PRIORITY_USER);
    }
    dlclose(gtk);
    return iw->titlebar_provider;
}

// Read "#rrggbb" from path
static bool
sc_ika_window_load_titlebar_color(const char *path, uint8_t color[3]) {
    FILE *file = fopen(path, "r");
    if (!file) {
        return false;
    }
    unsigned r, g, b;
    bool ok = fscanf(file, "#%2x%2x%2x", &r, &g, &b) == 3;
    fclose(file);
    if (ok) {
        color[0] = r;
        color[1] = g;
        color[2] = b;
    }
    return ok;
}

// Write "#rrggbb" to path (atomically)
static void
sc_ika_window_save_titlebar_color(const char *path, const uint8_t color[3]) {
    char *tmp_path;
    if (asprintf(&tmp_path, "%s.tmp.%ld", path, (long) getpid()) == -1) {
        LOG_OOM();
        return;
    }
    FILE *file = fopen(tmp_path, "w");
    if (!file) {
        LOGW("Could not open %s: %s", tmp_path, strerror(errno));
        free(tmp_path);
        return;
    }
    bool ok = fprintf(file, "#%02x%02x%02x\n", color[0], color[1],
                      color[2]) > 0;
    ok &= fclose(file) == 0;
    ok = ok && rename(tmp_path, path) == 0;
    if (!ok) {
        LOGW("Could not save the title bar color to %s: %s", path,
             strerror(errno));
        unlink(tmp_path);
    }
    free(tmp_path);
}

// The plugin redraws its title bar when the title changes: change it and back
// (a zero-width space)
static void
sc_ika_window_redraw_titlebar(struct sc_ika_window *iw) {
    const char *title = SDL_GetWindowTitle(iw->window);
    char *saved = strdup(title ? title : "");
    if (!saved) {
        return;
    }
    size_t len = strlen(saved);
    char *changed = malloc(len + 4);
    if (changed) {
        memcpy(changed, saved, len);
        memcpy(changed + len, "\xe2\x80\x8b", 4);
        SDL_SetWindowTitle(iw->window, changed);
        free(changed);
    }
    SDL_SetWindowTitle(iw->window, saved);
    free(saved);
}

void
sc_ika_window_set_titlebar_color(struct sc_ika_window *iw, uint8_t r,
                                 uint8_t g, uint8_t b) {
    if (iw->has_titlebar_color && iw->titlebar_color[0] == r
            && iw->titlebar_color[1] == g && iw->titlebar_color[2] == b) {
        return;
    }
    SDL_WindowFlags flags = SDL_GetWindowFlags(iw->window);
    if ((flags & (SDL_WINDOW_BORDERLESS | SDL_WINDOW_FULLSCREEN))
            || !sc_ika_window_init_titlebar(iw)) {
        return;
    }

    // Relative luminance, in thousandths
    bool light = 2126 * r + 7152 * g + 722 * b > 500 * 255 * 10;
    const char *text = light ? "#000000" : "#ffffff";
    char css[512];
    snprintf(css, sizeof(css),
             "headerbar.default-decoration, "
             "headerbar.default-decoration:backdrop {"
             " background: #%02x%02x%02x; background-image: none;"
             " border-color: #%02x%02x%02x; box-shadow: none; }\n"
             "headerbar.default-decoration .title, "
             "headerbar.default-decoration:backdrop .title, "
             "headerbar.default-decoration button, "
             "headerbar.default-decoration:backdrop button {"
             " color: %s; }\n",
             r, g, b, r, g, b, text);
    if (!iw->gtk_css_provider_load_from_data(iw->titlebar_provider, css, -1,
                                             NULL)) {
        return;
    }
    iw->titlebar_color[0] = r;
    iw->titlebar_color[1] = g;
    iw->titlebar_color[2] = b;
    iw->has_titlebar_color = true;
    if (iw->titlebar_color_file) {
        sc_ika_window_save_titlebar_color(iw->titlebar_color_file,
                                          iw->titlebar_color);
    }
    sc_ika_window_redraw_titlebar(iw);
}

// The title bar on WSLg looks like Windows 11's, sized for Windows' display
// scale (IKA_WINDOWS_SCALE, in percent, which ika reads from WSLg): its height,
// its buttons and their glyphs, and its title in Segoe UI Variable
// (IKA_CAPTION_FONT, ika's copy of the font Windows has).
//
// libdecor's GTK plugin draws the buttons' icons at 16 px whatever the button
// size, so the icons are shrunk away and the glyphs are drawn as the buttons'
// backgrounds, symbolic icons written for the pixel size (1-pixel lines, as
// Windows draws them) and colored like the button's text.

// ika's own window (wslg_caption in tools/ika-lib/window.sh) mirrors these metrics, the
// glyphs and the CSS for its title bar: a change here goes there too.

// Windows 11's caption metrics at 100%
#define SC_CAPTION_HEIGHT 32
#define SC_CAPTION_BUTTON_WIDTH 46
#define SC_CAPTION_GLYPH 10
#define SC_CAPTION_FONT_SIZE 12
#define SC_CAPTION_TITLE_PADDING 12
#define SC_CAPTION_RADIUS 8

// Append to buf the path of a rounded rectangle outline t thick (even-odd)
static void
sc_caption_append_ring(char *buf, size_t size, double x, double y, double w,
                       double h, double r, double t) {
    for (unsigned i = 0; i < 2; ++i) {
        double rr = r < 0 ? 0 : r;
        if (rr > w / 2) {
            rr = w / 2;
        }
        if (rr > h / 2) {
            rr = h / 2;
        }
        size_t len = strlen(buf);
        snprintf(buf + len, size - len,
                 "M%.3f %.3fh%.3fa%.3f %.3f 0 0 1 %.3f %.3fv%.3f"
                 "a%.3f %.3f 0 0 1 %.3f %.3fh%.3fa%.3f %.3f 0 0 1 %.3f %.3f"
                 "v%.3fa%.3f %.3f 0 0 1 %.3f %.3fz",
                 x + rr, y, w - 2 * rr, rr, rr, rr, rr, h - 2 * rr,
                 rr, rr, -rr, rr, -(w - 2 * rr), rr, rr, -rr, -rr,
                 -(h - 2 * rr), rr, rr, rr, -rr);
        // Then the inside, which the even-odd rule cuts out
        x += t;
        y += t;
        w -= 2 * t;
        h -= 2 * t;
        r -= t;
    }
}

// Write a file atomically (another window may read it meanwhile)
static bool
sc_caption_write_file(const char *path, const char *data) {
    char *tmp_path;
    if (asprintf(&tmp_path, "%s.tmp.%ld", path, (long) getpid()) == -1) {
        LOG_OOM();
        return false;
    }
    FILE *file = fopen(tmp_path, "w");
    bool ok = file && fputs(data, file) >= 0;
    if (file) {
        ok &= fclose(file) == 0;
    }
    ok = ok && rename(tmp_path, path) == 0;
    if (!ok) {
        LOGW("Could not write %s: %s", path, strerror(errno));
        unlink(tmp_path);
    }
    free(tmp_path);
    return ok;
}

// librsvg and cairo, which GTK's SVG icon loader is built on, found at run
// time: they rasterize the glyphs into symbolic PNGs (black on transparent,
// which GTK colors like the text in memory). GTK loads an SVG icon through
// gdk-pixbuf, once per color, which on Ubuntu 26.04 goes to a sandboxed
// loader process: 25 ms per load, half a second per window and a stall at
// each hover. A host without librsvg keeps the SVGs.
struct sc_caption_raster {
    void *rsvg;
    void *cairo;
    void *(*handle_new)(const unsigned char *, unsigned long, void **);
    int (*render)(void *, void *, const double *, void **);
    void (*unref)(void *);
    void *(*surface_create)(int, int, int);
    void *(*cr_create)(void *);
    void (*cr_destroy)(void *);
    int (*write_png)(void *, const char *);
    void (*surface_destroy)(void *);
};

static bool
sc_caption_raster_open(struct sc_caption_raster *r) {
    memset(r, 0, sizeof(*r));
    r->rsvg = dlopen("librsvg-2.so.2", RTLD_LAZY);
    r->cairo = dlopen("libcairo.so.2", RTLD_LAZY);
    void *gobject = dlopen("libgobject-2.0.so.0", RTLD_LAZY | RTLD_NOLOAD);
    if (r->rsvg && r->cairo && gobject) {
        r->handle_new = (void *(*)(const unsigned char *, unsigned long,
                                   void **))
            dlsym(r->rsvg, "rsvg_handle_new_from_data");
        r->render = (int (*)(void *, void *, const double *, void **))
            dlsym(r->rsvg, "rsvg_handle_render_document");
        r->unref = (void (*)(void *)) dlsym(gobject, "g_object_unref");
        r->surface_create = (void *(*)(int, int, int))
            dlsym(r->cairo, "cairo_image_surface_create");
        r->cr_create = (void *(*)(void *)) dlsym(r->cairo, "cairo_create");
        r->cr_destroy = (void (*)(void *)) dlsym(r->cairo, "cairo_destroy");
        r->write_png = (int (*)(void *, const char *))
            dlsym(r->cairo, "cairo_surface_write_to_png");
        r->surface_destroy = (void (*)(void *))
            dlsym(r->cairo, "cairo_surface_destroy");
    }
    if (gobject) {
        dlclose(gobject);
    }
    if (r->handle_new && r->render && r->unref && r->surface_create
            && r->cr_create && r->cr_destroy && r->write_png
            && r->surface_destroy) {
        return true;
    }
    if (r->rsvg) {
        dlclose(r->rsvg);
    }
    if (r->cairo) {
        dlclose(r->cairo);
    }
    memset(r, 0, sizeof(*r));
    return false;
}

static void
sc_caption_raster_close(struct sc_caption_raster *r) {
    if (r->rsvg) {
        dlclose(r->rsvg);
    }
    if (r->cairo) {
        dlclose(r->cairo);
    }
    memset(r, 0, sizeof(*r));
}

// Rasterize svg, drawn in black, into the size x size PNG at path
static bool
sc_caption_rasterize(struct sc_caption_raster *r, const char *svg, int size,
                     const char *path) {
    void *handle = r->handle_new((const unsigned char *) svg, strlen(svg),
                                 NULL);
    if (!handle) {
        return false;
    }
    void *surface = r->surface_create(0 /* CAIRO_FORMAT_ARGB32 */, size,
                                      size);
    void *cr = r->cr_create(surface);
    const double viewport[4] = {0, 0, size, size};
    bool ok = r->render(handle, cr, viewport, NULL);
    r->cr_destroy(cr);
    r->unref(handle);
    char *tmp_path = NULL;
    if (ok && asprintf(&tmp_path, "%s.tmp.%ld", path, (long) getpid()) == -1) {
        LOG_OOM();
        ok = false;
    }
    if (ok) {
        ok = r->write_png(surface, tmp_path) == 0 /* CAIRO_STATUS_SUCCESS */
          && rename(tmp_path, path) == 0;
        if (!ok) {
            unlink(tmp_path);
        }
    }
    free(tmp_path);
    r->surface_destroy(surface);
    if (!ok) {
        LOGW("Could not rasterize %s", path);
    }
    return ok;
}

// The plugin's buttons carry GTK images of the theme's window-*-symbolic
// icons, shrunk away by the CSS but loaded all the same, six loads each at
// the start. An icon theme of empty stand-ins in dir, made the GTK's theme by
// the caller, takes their place; the glyphs, and all else, fall through to
// hicolor and to dir itself. Returns false when it could not be written.
static bool
sc_caption_write_stub_theme(struct sc_caption_raster *r, const char *dir) {
    static const char *const names[] = {
        "minimize", "maximize", "restore", "close",
    };
    char path[PATH_MAX];
    snprintf(path, sizeof(path), "%s/ika-caption", dir);
    if (mkdir(path, 0700) && errno != EEXIST) {
        return false;
    }
    snprintf(path, sizeof(path), "%s/ika-caption/16x16", dir);
    if (mkdir(path, 0700) && errno != EEXIST) {
        return false;
    }
    snprintf(path, sizeof(path), "%s/ika-caption/16x16/ui", dir);
    if (mkdir(path, 0700) && errno != EEXIST) {
        return false;
    }
    for (unsigned i = 0; i < 4; ++i) {
        snprintf(path, sizeof(path),
                 "%s/ika-caption/16x16/ui/window-%s-symbolic.symbolic.png",
                 dir, names[i]);
        if (!sc_caption_rasterize(r, "<svg xmlns=\"http://www.w3.org/2000/svg\""
                                  " width=\"16\" height=\"16\"/>", 16, path)) {
            return false;
        }
    }
    snprintf(path, sizeof(path), "%s/ika-caption/index.theme", dir);
    return sc_caption_write_file(path,
        "[Icon Theme]\n"
        "Name=Ika caption\n"
        "Comment=Stand-ins for the title bar buttons' icons, which ika draws"
        " as the buttons' backgrounds\n"
        "Directories=16x16/ui\n"
        "\n"
        "[16x16/ui]\n"
        "Size=16\n"
        "Type=Fixed\n"
        "Context=Actions\n");
}

// Write the caption glyphs, g x g pixels, as symbolic icons into dir: SVGs,
// and PNGs of them where librsvg is there (which GTK prefers). *stub_theme
// tells whether the stand-in theme (sc_caption_write_stub_theme) is in dir.
static bool
sc_caption_write_glyphs(const char *dir, int g, bool *stub_theme) {
    static const char *const names[] = {
        "minimize", "maximize", "restore", "close",
    };
    struct sc_caption_raster raster;
    bool rasterize = sc_caption_raster_open(&raster);
    *stub_theme = rasterize && sc_caption_write_stub_theme(&raster, dir);
    double r = g * 0.15 < 1 ? 1 : g * 0.15;
    int front = (int) (g * 0.8 + 0.5);
    int off = g - front;
    double d = 0.70710678; // half the width of a 1-pixel diagonal, projected
    for (unsigned i = 0; i < 4; ++i) {
        char path_data[2048] = "";
        char clipped[1024] = "";
        switch (i) {
            case 0:
                // A whole pixel row, so that the line stays sharp
                snprintf(path_data, sizeof(path_data), "M0 %dh%dv1H0z",
                         g / 2, g);
                break;
            case 1:
                sc_caption_append_ring(path_data, sizeof(path_data), 0, 0, g,
                                       g, r, 1);
                break;
            case 2: {
                // The front window bottom left, the back one's outline
                // clipped where the front one covers it (and a pixel apart)
                sc_caption_append_ring(path_data, sizeof(path_data), 0, off,
                                       front, front, r * 0.8, 1);
                char back[1024] = "";
                sc_caption_append_ring(back, sizeof(back), off, 0, front,
                                       front, r * 0.8, 1);
                snprintf(clipped, sizeof(clipped),
                         "<clipPath id=\"c\"><path clip-rule=\"evenodd\" "
                         "d=\"M0 0H%dV%dH0zM0 %dH%dV%dH0z\"/></clipPath>"
                         "<path fill=\"#000\" fill-rule=\"evenodd\" "
                         "clip-path=\"url(#c)\" d=\"%s\"/>",
                         g, g, g - front - 1, front + 1, g, back);
                break;
            }
            default:
                snprintf(path_data, sizeof(path_data),
                         "M0 %.3fL%.3f 0L%d %.3fL%.3f %dz"
                         "M%.3f 0L%d %.3fL%.3f %dL0 %.3fz",
                         d, d, g, g - d, g - d, g,
                         g - d, g, d, d, g, g - d);
                break;
        }
        // Black: a symbolic PNG's black is the text color to GTK (an SVG's
        // fill it overrides)
        char svg[4096];
        snprintf(svg, sizeof(svg),
                 "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%d\" "
                 "height=\"%d\" viewBox=\"0 0 %d %d\">%s<path fill=\"#000\" "
                 "fill-rule=\"evenodd\" d=\"%s\"/></svg>\n",
                 g, g, g, g, clipped, path_data);
        char path[PATH_MAX];
        snprintf(path, sizeof(path), "%s/ika-caption-%s-symbolic.svg", dir,
                 names[i]);
        if (!sc_caption_write_file(path, svg)) {
            sc_caption_raster_close(&raster);
            return false;
        }
        // A stale PNG would be preferred to the SVG
        snprintf(path, sizeof(path),
                 "%s/ika-caption-%s-symbolic.symbolic.png", dir, names[i]);
        if (!rasterize || !sc_caption_rasterize(&raster, svg, g, path)) {
            unlink(path);
        }
    }
    sc_caption_raster_close(&raster);
    return true;
}

// The directory for the glyphs of size g, created; NULL on error
static char *
sc_caption_glyph_dir(int g) {
    const char *runtime = getenv("XDG_RUNTIME_DIR");
    char *base;
    int ret = runtime && *runtime
            ? asprintf(&base, "%s/ika-caption", runtime)
            : asprintf(&base, "/tmp/ika-caption-%ld", (long) getuid());
    if (ret == -1) {
        LOG_OOM();
        return NULL;
    }
    char *dir;
    if (asprintf(&dir, "%s/%dpx", base, g) == -1) {
        LOG_OOM();
        free(base);
        return NULL;
    }
    bool ok = (!mkdir(base, 0700) || errno == EEXIST)
           && (!mkdir(dir, 0700) || errno == EEXIST);
    if (!ok) {
        LOGW("Could not create %s: %s", dir, strerror(errno));
        free(dir);
        dir = NULL;
    }
    free(base);
    return dir;
}

// Make the font at path available to the GTK that libdecor's plugin loaded:
// add it to fontconfig, and have Pango reread fontconfig if it already did
static void
sc_caption_add_font(const char *path) {
    void *fc = dlopen("libfontconfig.so.1", RTLD_LAZY | RTLD_NOLOAD);
    if (!fc) {
        return;
    }
    int (*app_font_add_file)(void *, const char *) =
        (int (*)(void *, const char *)) dlsym(fc, "FcConfigAppFontAddFile");
    bool added = app_font_add_file && app_font_add_file(NULL, path);
    dlclose(fc);
    if (!added) {
        LOGW("Could not add the title bar font %s", path);
        return;
    }

    void *pango = dlopen("libpangoft2-1.0.so.0", RTLD_LAZY | RTLD_NOLOAD);
    void *pango_cairo =
        dlopen("libpangocairo-1.0.so.0", RTLD_LAZY | RTLD_NOLOAD);
    if (pango && pango_cairo) {
        void *(*font_map_get_default)(void) = (void *(*)(void))
            dlsym(pango_cairo, "pango_cairo_font_map_get_default");
        void (*config_changed)(void *) = (void (*)(void *))
            dlsym(pango, "pango_fc_font_map_config_changed");
        if (font_map_get_default && config_changed) {
            config_changed(font_map_get_default());
        }
    }
    if (pango) {
        dlclose(pango);
    }
    if (pango_cairo) {
        dlclose(pango_cairo);
    }
}

// Give the title bar Windows 11's look (see above), on WSLg, once
static void
sc_ika_window_init_caption(struct sc_ika_window *iw) {
    const char *scale_env = getenv("IKA_WINDOWS_SCALE");
    if (!iw->wslg || !scale_env || !*scale_env
            || (SDL_GetWindowFlags(iw->window) & SDL_WINDOW_BORDERLESS)) {
        return;
    }
    long pct = strtol(scale_env, NULL, 10);
    if (pct < 100 || pct > 500) {
        pct = 100;
    }
#define SC_CAPTION_PX(v) ((int) ((v) * pct / 100.0 + 0.5))
    int glyph = SC_CAPTION_PX(SC_CAPTION_GLYPH);

    void *gtk = dlopen("libgtk-3.so.0", RTLD_LAZY | RTLD_NOLOAD);
    if (!gtk) {
        return;
    }
    void *(*css_provider_new)(void) = (void *(*)(void))
        dlsym(gtk, "gtk_css_provider_new");
    bool (*css_provider_load)(void *, const char *, long, void **) =
        (bool (*)(void *, const char *, long, void **))
        dlsym(gtk, "gtk_css_provider_load_from_data");
    void (*add_provider_for_screen)(void *, void *, unsigned) =
        (void (*)(void *, void *, unsigned))
        dlsym(gtk, "gtk_style_context_add_provider_for_screen");
    void *(*screen_get_default)(void) = (void *(*)(void))
        dlsym(gtk, "gdk_screen_get_default");
    void *(*icon_theme_get_default)(void) = (void *(*)(void))
        dlsym(gtk, "gtk_icon_theme_get_default");
    void (*icon_theme_append_search_path)(void *, const char *) =
        (void (*)(void *, const char *))
        dlsym(gtk, "gtk_icon_theme_append_search_path");
    void *(*settings_get_default)(void) = (void *(*)(void))
        dlsym(gtk, "gtk_settings_get_default");
    void (*object_set)(void *, const char *, ...) =
        (void (*)(void *, const char *, ...)) dlsym(gtk, "g_object_set");
    void *screen = screen_get_default ? screen_get_default() : NULL;
    if (!css_provider_new || !css_provider_load || !add_provider_for_screen
            || !screen || !icon_theme_get_default
            || !icon_theme_append_search_path || !settings_get_default
            || !object_set) {
        // GTK stays loaded by the plugin
        dlclose(gtk);
        return;
    }

    char *dir = sc_caption_glyph_dir(glyph);
    bool stub_theme = false;
    if (!dir || !sc_caption_write_glyphs(dir, glyph, &stub_theme)) {
        free(dir);
        dlclose(gtk);
        return;
    }
    icon_theme_append_search_path(icon_theme_get_default(), dir);
    free(dir);

    // Windows windows have the three buttons (GNOME's default, without
    // Ubuntu's desktop settings, is the close button only)
    void *settings = settings_get_default();
    if (settings) {
        object_set(settings, "gtk-decoration-layout",
                   ":minimize,maximize,close", NULL);
        if (stub_theme) {
            object_set(settings, "gtk-icon-theme-name", "ika-caption", NULL);
        }
    }

    const char *font = getenv("IKA_CAPTION_FONT");
    if (font && *font) {
        sc_caption_add_font(font);
    }

    char css[4096];
    snprintf(css, sizeof(css),
        "headerbar.default-decoration {"
        " min-height: %dpx; padding: 0 0 0 %dpx; margin: 0;"
        " border-radius: %dpx %dpx 0 0;"
        " font-family: \"Segoe UI Variable Text\", \"Segoe UI Variable\","
        " \"Segoe UI\", sans-serif; font-size: %dpx; }\n"
        "window.maximized headerbar.default-decoration { border-radius: 0; }\n"
        "headerbar.default-decoration .title {"
        " font-weight: normal; font-size: %dpx; }\n"
        "headerbar.default-decoration:backdrop .title,"
        " headerbar.default-decoration:backdrop button.titlebutton {"
        " opacity: 0.55; }\n"
        "headerbar.default-decoration button.titlebutton {"
        " min-width: %dpx; min-height: %dpx; padding: 0;"
        // Cancel the header bar's spacing: the buttons touch
        " margin: 0 -3px;"
        " border: none; border-radius: 0; box-shadow: none; outline: none;"
        " background-color: transparent; background-repeat: no-repeat;"
        " background-position: center; background-size: %dpx %dpx; }\n"
        // The plugin's own 16 px icon
        "headerbar.default-decoration button.titlebutton image {"
        " -gtk-icon-transform: scale(0.01); }\n"
        "headerbar.default-decoration button.titlebutton.minimize {"
        " background-image: -gtk-icontheme(\"ika-caption-minimize-symbolic\"); }\n"
        "headerbar.default-decoration button.titlebutton.maximize {"
        " background-image: -gtk-icontheme(\"ika-caption-maximize-symbolic\"); }\n"
        "window.maximized headerbar.default-decoration"
        " button.titlebutton.maximize {"
        " background-image: -gtk-icontheme(\"ika-caption-restore-symbolic\"); }\n"
        "headerbar.default-decoration button.titlebutton.close {"
        " background-image: -gtk-icontheme(\"ika-caption-close-symbolic\");"
        // Flush with the bar's edge, its hover fill following the bar's
        // rounded corner (the plugin draws the buttons unclipped)
        " margin-right: 0; border-radius: 0 %dpx 0 0; }\n"
        "window.maximized headerbar.default-decoration"
        " button.titlebutton.close { border-radius: 0; }\n"
        "headerbar.default-decoration button.titlebutton:hover {"
        " background-color: alpha(currentColor, 0.06); }\n"
        "headerbar.default-decoration button.titlebutton:active {"
        " background-color: alpha(currentColor, 0.04); }\n"
        "headerbar.default-decoration button.titlebutton.close:hover {"
        " background-color: #c42b1c; color: #ffffff; }\n"
        "headerbar.default-decoration button.titlebutton.close:active {"
        " background-color: rgba(196, 43, 28, 0.9); color: #ffffff; }\n",
        SC_CAPTION_PX(SC_CAPTION_HEIGHT),
        SC_CAPTION_PX(SC_CAPTION_TITLE_PADDING),
        SC_CAPTION_PX(SC_CAPTION_RADIUS), SC_CAPTION_PX(SC_CAPTION_RADIUS),
        SC_CAPTION_PX(SC_CAPTION_FONT_SIZE),
        SC_CAPTION_PX(SC_CAPTION_FONT_SIZE),
        SC_CAPTION_PX(SC_CAPTION_BUTTON_WIDTH),
        SC_CAPTION_PX(SC_CAPTION_HEIGHT), glyph, glyph,
        SC_CAPTION_PX(SC_CAPTION_RADIUS));
#undef SC_CAPTION_PX

    void *provider = css_provider_new();
    if (provider && css_provider_load(provider, css, -1, NULL)) {
        // Next to the color provider: that one sets the colors only
        add_provider_for_screen(screen, provider,
                                SC_GTK_STYLE_PROVIDER_PRIORITY_USER);
        sc_ika_window_redraw_titlebar(iw);
    }
    dlclose(gtk);
}

void
sc_ika_window_init(struct sc_ika_window *iw, SDL_Window *window) {
    iw->window = window;
    iw->titlebar_tried = false;
    iw->titlebar_provider = NULL;
    iw->has_titlebar_color = false;
    iw->wslg = sc_ika_window_is_wslg();
    sc_ika_window_init_caption(iw);
    // The color the app's title bar had last time, until the content shows
    // its own
    const char *titlebar_color_file = getenv("IKA_TITLEBAR_COLOR_FILE");
    if (titlebar_color_file && !*titlebar_color_file) {
        titlebar_color_file = NULL;
    }
    iw->titlebar_color_file = NULL;
    uint8_t saved_color[3];
    if (titlebar_color_file
            && sc_ika_window_load_titlebar_color(titlebar_color_file,
                                                 saved_color)) {
        sc_ika_window_set_titlebar_color(iw, saved_color[0], saved_color[1],
                                         saved_color[2]);
    }
    iw->titlebar_color_file = titlebar_color_file;
    iw->wslg_refresh_tick = 0;
    iw->wslg_refresh_pending = false;
    iw->corner_press = false;
    for (unsigned i = 0; i < 3; ++i) {
        iw->border_color[i] = SC_WINDOW_BORDER_GRAY;
    }

    SDL_WindowFlags flags = SDL_GetWindowFlags(window);
    bool borderless = flags & SDL_WINDOW_BORDERLESS;

    // Trixie.apk: the window's own title bar, for a borderless window
    iw->on_back = NULL;
    iw->on_back_data = NULL;
    iw->bar = 0;
    iw->bar_menu_press = false;
    iw->bar_drag = false;
    iw->bar_dragged = false;
    if (borderless) {
        sc_ika_titlebar_init(&iw->titlebar);
        if (sc_ika_titlebar_enabled(&iw->titlebar)) {
            float density = sc_ika_window_get_pixel_density(window);
            iw->bar = MAX((int) (iw->titlebar.height_px / density + 0.5f), 1);
            const char *driver = SDL_GetCurrentVideoDriver();
            if (driver && !strcmp(driver, "x11")) {
                long height = iw->titlebar.height_px;
                sc_ika_window_with_x11(window,
                                       sc_ika_window_set_x11_title_bar_cb,
                                       &height);
            }
        }
    } else {
        iw->titlebar = (struct sc_ika_titlebar) {0};
    }

    // Only a transparent window can hold the invisible margin
    iw->margin_backend = flags & SDL_WINDOW_TRANSPARENT
                       ? sc_ika_window_get_margin_backend(borderless)
                       : SC_IKA_WINDOW_MARGIN_NONE;
    iw->margin = iw->margin_backend != SC_IKA_WINDOW_MARGIN_NONE
               ? SC_WINDOW_MARGIN : 0;
    iw->expected_width = 0;
    iw->expected_height = 0;
    iw->compositor_width = 0;
    iw->compositor_height = 0;
    iw->snap_width = 0;
    iw->snap_height = 0;
    iw->wayland = NULL;
    if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_WAYLAND) {
        iw->wayland = dlopen("libwayland-client.so.0", RTLD_LAZY | RTLD_NOLOAD);
        if (!iw->wayland) {
            LOGW("libwayland-client not loaded, no window margin");
            iw->margin_backend = SC_IKA_WINDOW_MARGIN_NONE;
            iw->margin = 0;
        }
    }

    sc_ika_window_update_min_size(iw);

    if (!SDL_SetWindowHitTest(window, sc_ika_window_hit_test, iw)) {
        LOGW("Could not set window hit test: %s", SDL_GetError());
    }

    sc_ika_window_follow_x11_state(window);

#ifdef __linux__
    sc_ika_window_apply_gtk_theme_variant(window);
#endif
}

void
sc_ika_window_destroy(struct sc_ika_window *iw) {
    sc_ika_window_unfollow_x11_state(iw->window);
    sc_ika_titlebar_destroy(&iw->titlebar);
    if (iw->wayland) {
        dlclose(iw->wayland);
    }
}

struct sc_size
sc_ika_window_get_content_size(struct sc_ika_window *iw) {
    int w, h;
    if (!SDL_GetWindowSize(iw->window, &w, &h)) {
        return (struct sc_size) {0, 0};
    }
    w = MAX(w - 2 * iw->margin, 1);
    h = MAX(h - 2 * iw->margin - iw->bar, 1);
    return (struct sc_size) {MIN(w, 0xFFFF), MIN(h, 0xFFFF)};
}

SDL_Rect
sc_ika_window_get_content_pixel_rect(struct sc_ika_window *iw) {
    int w, h;
    if (!SDL_GetWindowSizeInPixels(iw->window, &w, &h)) {
        return (SDL_Rect) {0, 0, 0, 0};
    }
    float density = sc_ika_window_get_pixel_density(iw->window);
    int m = iw->margin * density + 0.5f;
    int bar = iw->bar ? iw->titlebar.height_px : 0;
    return (SDL_Rect) {m, m + bar, MAX(w - 2 * m, 1), MAX(h - 2 * m - bar, 1)};
}

// The largest length, at most 3 points shorter, whose size in pixels is even
static int
sc_ika_window_snap_length(int length, float density) {
    for (int i = 0; i < 4 && length - i > 1; ++i) {
        int pixels = (int) SDL_roundf((length - i) * density);
        if (!(pixels & 1)) {
            return length - i;
        }
    }
    return length;
}

void
sc_ika_window_set_content_size(struct sc_ika_window *iw, struct sc_size size) {
    // The margin is applied on change if the window is maximized or fullscreen
    int m = sc_ika_window_is_constrained(iw->window) ? 0 : iw->margin;
    int w = size.width + 2 * m;
    int h = size.height + 2 * m + iw->bar;
    if (!sc_ika_window_is_constrained(iw->window)) {
        float density = sc_ika_window_get_pixel_density(iw->window);
        w = sc_ika_window_snap_length(w, density);
        h = sc_ika_window_snap_length(h, density);
    }
    iw->expected_width = w;
    iw->expected_height = h;
    if (!SDL_SetWindowSize(iw->window, w, h)) {
        LOGW("Could not set window size: %s", SDL_GetError());
    }
    sc_ika_window_apply_margin(iw);
}

void
sc_ika_window_snap_even(struct sc_ika_window *iw) {
    if (sc_ika_window_is_constrained(iw->window)) {
        return;
    }

    int pw, ph, w, h;
    if (!SDL_GetWindowSizeInPixels(iw->window, &pw, &ph)
            || !SDL_GetWindowSize(iw->window, &w, &h)
            || w <= 0 || h <= 0) {
        return;
    }
    if (!(pw & 1) && !(ph & 1)) {
        iw->snap_width = 0;
        iw->snap_height = 0;
        return;
    }
    if (w == iw->snap_width && h == iw->snap_height) {
        // Already tried from this size: the compositor keeps it (a tiled
        // window)
        return;
    }
    iw->snap_width = w;
    iw->snap_height = h;

    // The density that the compositor gave, to find a size that rounds to even
    int nw = (pw & 1) ? sc_ika_window_snap_length(w, (float) pw / w) : w;
    int nh = (ph & 1) ? sc_ika_window_snap_length(h, (float) ph / h) : h;
    iw->expected_width = nw;
    iw->expected_height = nh;
    if (!SDL_SetWindowSize(iw->window, nw, nh)) {
        LOGW("Could not set window size: %s", SDL_GetError());
    }
    sc_ika_window_apply_margin(iw);
}

void
sc_ika_window_on_changed(struct sc_ika_window *iw) {
    if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_NONE) {
        return;
    }

    bool constrained = sc_ika_window_is_constrained(iw->window);
    int margin = constrained ? 0 : SC_WINDOW_MARGIN;
    bool margin_changed = margin != iw->margin;
    iw->margin = margin;

    if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_WAYLAND) {
        int w, h;
        bool has_size = SDL_GetWindowSize(iw->window, &w, &h);
        if (!margin) {
            // Resize on restore
            iw->expected_width = 0;
            iw->expected_height = 0;
            iw->compositor_width = 0;
            iw->compositor_height = 0;
        } else if (has_size && w == iw->expected_width
                            && h == iw->expected_height) {
            // The margin was added
            iw->compositor_width = 0;
            iw->compositor_height = 0;
        } else if (has_size) {
            // Unless the compositor insists on the size it gave just before
            if (w != iw->compositor_width || h != iw->compositor_height) {
                // The compositor sized the window geometry, which is the
                // content: add the margin, on the sides it sized. A side
                // still at the size asked for already holds it: SDL fits a
                // new window into the configure bounds, and on a work area
                // as tall as the window only the height changes. The
                // margin added around the width too made the window wider
                // at each start.
                iw->compositor_width = w;
                iw->compositor_height = h;
                iw->expected_width =
                    w == iw->expected_width ? w : w + 2 * margin;
                iw->expected_height =
                    h == iw->expected_height ? h : h + 2 * margin;
                if (!SDL_SetWindowSize(iw->window, iw->expected_width,
                                       iw->expected_height)) {
                    LOGW("Could not set window size: %s", SDL_GetError());
                }
            }
        }
    }

    sc_ika_window_apply_margin(iw);
    if (margin_changed) {
        sc_ika_window_update_min_size(iw);
        if (iw->margin_backend == SC_IKA_WINDOW_MARGIN_X11 && margin) {
            // On restore, the window manager gives the window the size of
            // its frame, saved without a margin: add it around
            int x, y, w, h;
            if (SDL_GetWindowPosition(iw->window, &x, &y)
                    && SDL_GetWindowSize(iw->window, &w, &h)) {
                SDL_SetWindowSize(iw->window, w + 2 * margin, h + 2 * margin);
                SDL_SetWindowPosition(iw->window, x - margin, y - margin);
            }
        }
    }
}

void
sc_ika_window_update_min_size(struct sc_ika_window *iw) {
    float scale = MAX(sc_ika_window_get_content_scale(iw->window), 1);
    int w = SC_WINDOW_MIN_WIDTH * scale + 0.5f + 2 * iw->margin;
    int h = SC_WINDOW_MIN_HEIGHT * scale + 0.5f + 2 * iw->margin;
    if (!SDL_SetWindowMinimumSize(iw->window, w, h)) {
        LOGW("Could not set window minimum size: %s", SDL_GetError());
    }
}

// Trixie.apk: the pointer moved during a press on the title bar: the window
// follows it, as the window manager's own title bar has it. Once it has moved
// further than a click may, a maximized window leaves maximize first, at
// 100% x 45% of the desktop's room in portrait, 50% x 100% in landscape, under
// the pointer at the same place across it.
static void
sc_ika_window_titlebar_drag(struct sc_ika_window *iw) {
    float x, y;
    SDL_GetGlobalMouseState(&x, &y);
    if (!iw->bar_dragged) {
        float dx = x - iw->bar_drag_x;
        float dy = y - iw->bar_drag_y;
        if (dx * dx + dy * dy <= SC_WINDOW_CLICK_MOVE_TOLERANCE
                                * SC_WINDOW_CLICK_MOVE_TOLERANCE) {
            return;
        }
        iw->bar_dragged = true;
        if (SDL_GetWindowFlags(iw->window) & SDL_WINDOW_MAXIMIZED) {
            int w0, h0, w1, h1;
            bool sized = SDL_GetWindowSize(iw->window, &w0, &h0);
            if (!SDL_RestoreWindow(iw->window)) {
                LOGW("Could not restore window: %s", SDL_GetError());
                iw->bar_drag = false;
                return;
            }
            SDL_SyncWindow(iw->window);
            // In the desktop's room: in portrait all its width and 45% of
            // its height, in landscape half its width and all its height,
            // or the least the window takes where that is more
            SDL_DisplayID display = SDL_GetDisplayForWindow(iw->window);
            SDL_Rect room;
            if (display && SDL_GetDisplayUsableBounds(display, &room)) {
                int min_w = 0, min_h = 0;
                SDL_GetWindowMinimumSize(iw->window, &min_w, &min_h);
                bool portrait = room.h > room.w;
                float fw = portrait ? 1.0f : 0.5f;
                float fh = portrait ? 0.45f : 1.0f;
                int w = SDL_max((int) (room.w * fw), min_w);
                int h = SDL_max((int) (room.h * fh), min_h);
                if (!SDL_SetWindowSize(iw->window, w, h)) {
                    LOGW("Could not resize window: %s", SDL_GetError());
                }
                SDL_SyncWindow(iw->window);
            }
            if (sized && w0 > 0 && SDL_GetWindowSize(iw->window, &w1, &h1)) {
                iw->bar_offset_x = iw->bar_offset_x * w1 / w0;
            }
        }
    }
    int wx = (int) (x - iw->bar_offset_x);
    int wy = (int) (y - iw->bar_offset_y);
    // The window sticks to the desktop's edges once it is within IKA_SNAP_WIDTH
    // pixels of them, as the window manager has the windows it moves itself
    // (its snap_width): this window is moved here, so the window manager's
    // own attraction never sees it
    static int snap = -1;
    if (snap < 0) {
        const char *env = getenv("IKA_SNAP_WIDTH");
        snap = env ? atoi(env) : 0;
        if (snap < 0 || snap > 200) {
            snap = 0;
        }
    }
    int w, h;
    SDL_Rect room;
    SDL_DisplayID display = SDL_GetDisplayForWindow(iw->window);
    if (snap && display && SDL_GetDisplayBounds(display, &room)
            && SDL_GetWindowSize(iw->window, &w, &h)) {
        // the edges of what is seen of the window, within its margin
        int margin = sc_ika_window_get_margin(iw);
        int left = wx + margin;
        int top = wy + margin;
        int right = wx + w - margin;
        int bottom = wy + h - margin;
        if (abs(left - room.x) <= snap) {
            wx = room.x - margin;
        } else if (abs(right - (room.x + room.w)) <= snap) {
            wx = room.x + room.w - w + margin;
        }
        if (abs(top - room.y) <= snap) {
            wy = room.y - margin;
        } else if (abs(bottom - (room.y + room.h)) <= snap) {
            wy = room.y + room.h - h + margin;
        }
    }
    if (!SDL_SetWindowPosition(iw->window, wx, wy)) {
        LOGW("Could not move window: %s", SDL_GetError());
    }
}

// Trixie.apk: the title bar let go after a move: at the top of the screen,
// the window is maximized, as the window manager does with its own
static void
sc_ika_window_titlebar_drop(struct sc_ika_window *iw) {
    float x, y;
    SDL_GetGlobalMouseState(&x, &y);
    SDL_DisplayID display = SDL_GetDisplayForWindow(iw->window);
    SDL_Rect bounds;
    if (display && SDL_GetDisplayBounds(display, &bounds)
            && y <= bounds.y && !SDL_MaximizeWindow(iw->window)) {
        LOGW("Could not maximize window: %s", SDL_GetError());
    }
}

// Trixie.apk: the title bar's part of an event. Return true if the event is
// the title bar's alone.
static bool
sc_ika_window_titlebar_event(struct sc_ika_window *iw, const SDL_Event *event) {
    struct sc_ika_titlebar *tb = &iw->titlebar;
    enum sc_ika_titlebar_button hover = tb->hover;
    bool active = tb->active;
    bool consumed = false;

    switch (event->type) {
        case SDL_EVENT_WINDOW_FOCUS_GAINED:
            tb->active = true;
            break;
        case SDL_EVENT_WINDOW_FOCUS_LOST:
            tb->active = false;
            tb->pressed = SC_IKA_TITLEBAR_NONE;
            iw->bar_drag = false;
            break;
        case SDL_EVENT_WINDOW_MOUSE_LEAVE:
            hover = SC_IKA_TITLEBAR_NONE;
            break;
        case SDL_EVENT_MOUSE_MOTION:
            if (iw->bar_drag) {
                consumed = true;
                sc_ika_window_titlebar_drag(iw);
                break;
            }
            hover = sc_ika_window_titlebar_button_at(iw, event->motion.x,
                                                     event->motion.y);
            // In the bar, but for a drag that started in the content
            consumed = tb->pressed != SC_IKA_TITLEBAR_NONE
                    || (!event->motion.state && event->motion.y < iw->bar);
            break;
        case SDL_EVENT_MOUSE_BUTTON_DOWN:
            if (event->button.y >= iw->bar) {
                break;
            }
            consumed = true;
            hover = sc_ika_window_titlebar_button_at(iw, event->button.x,
                                                     event->button.y);
            if (event->button.button == SDL_BUTTON_LEFT
                    && hover == SC_IKA_TITLEBAR_NONE) {
                // The rest of the bar: the window follows the pointer. Where
                // it was pressed comes from the event, not the pointer's
                // position now, which is already further when the press
                // and the moves arrive together (a finger)
                int wx, wy;
                if (SDL_GetWindowPosition(iw->window, &wx, &wy)) {
                    iw->bar_offset_x = event->button.x;
                    iw->bar_offset_y = event->button.y;
                    iw->bar_drag_x = wx + event->button.x;
                    iw->bar_drag_y = wy + event->button.y;
                    iw->bar_drag = true;
                    iw->bar_dragged = false;
                }
            } else if (event->button.button == SDL_BUTTON_LEFT) {
                tb->pressed = hover;
                tb->dirty = true;
            } else if (event->button.button == SDL_BUTTON_RIGHT) {
                iw->bar_menu_press = hover == SC_IKA_TITLEBAR_NONE;
            }
            break;
        case SDL_EVENT_MOUSE_BUTTON_UP: {
            if (event->button.button == SDL_BUTTON_LEFT && iw->bar_drag) {
                consumed = true;
                iw->bar_drag = false;
                if (iw->bar_dragged) {
                    sc_ika_window_titlebar_drop(iw);
                }
                break;
            }
            if (event->button.button == SDL_BUTTON_RIGHT
                    && iw->bar_menu_press) {
                // The window menu, once the button is up: the window manager
                // takes the pointer for the menu, and the window would not
                // see the button let go
                iw->bar_menu_press = false;
                consumed = true;
                // (the pointer device: any)
                float x, y;
                SDL_GetGlobalMouseState(&x, &y);
                struct sc_ika_window_x11_request menu = {
                    "_GTK_SHOW_WINDOW_MENU", {0, (long) x, (long) y, 0, 0},
                };
                sc_ika_window_with_x11(iw->window,
                                       sc_ika_window_send_x11_request_cb,
                                       &menu);
                break;
            }
            if (event->button.button != SDL_BUTTON_LEFT
                    || tb->pressed == SC_IKA_TITLEBAR_NONE) {
                consumed = event->button.y < iw->bar;
                break;
            }
            consumed = true;
            enum sc_ika_titlebar_button pressed = tb->pressed;
            tb->pressed = SC_IKA_TITLEBAR_NONE;
            tb->dirty = true;
            hover = sc_ika_window_titlebar_button_at(iw, event->button.x,
                                                     event->button.y);
            if (hover != pressed) {
                // Let go elsewhere: nothing
                break;
            }
            if (pressed == SC_IKA_TITLEBAR_BACK) {
                if (iw->on_back) {
                    iw->on_back(iw->on_back_data);
                }
            } else if (pressed == SC_IKA_TITLEBAR_MINIMIZE) {
                hover = SC_IKA_TITLEBAR_NONE;
                if (!SDL_MinimizeWindow(iw->window)) {
                    LOGW("Could not minimize window: %s", SDL_GetError());
                }
            }
            break;
        }
        case SDL_EVENT_MOUSE_WHEEL:
            consumed = event->wheel.mouse_y < iw->bar;
            break;
        default:
            break;
    }

    if (hover != tb->hover || active != tb->active) {
        tb->hover = hover;
        tb->dirty = true;
    }
    return consumed;
}

void
sc_ika_window_render_titlebar(struct sc_ika_window *iw,
                              SDL_Renderer *renderer) {
    int w, h;
    if (!iw->bar || !SDL_GetWindowSizeInPixels(iw->window, &w, &h)) {
        return;
    }
    sc_ika_titlebar_render(&iw->titlebar, renderer, w);
}

bool
sc_ika_window_handle_event(struct sc_ika_window *iw, const SDL_Event *event) {
    if (iw->bar && sc_ika_window_titlebar_event(iw, event)) {
        return true;
    }

    switch (event->type) {
        case SDL_EVENT_WINDOW_MOUSE_ENTER:
            if (iw->wslg_refresh_pending) {
                sc_ika_window_refresh_wslg_decorations(iw);
            }
            return false;
        case SDL_EVENT_MOUSE_BUTTON_DOWN: {
            iw->corner_press = false;
            if (!sc_ika_window_is_in_content(iw, event->button.x,
                                             event->button.y)) {
                // In the margin, owned by the resize edges
                return true;
            }
            if (event->button.button != SDL_BUTTON_LEFT) {
                return false;
            }
            if (!sc_ika_window_is_constrained(iw->window)
                    || !sc_ika_window_is_in_corner(iw, event->button.x,
                                                   event->button.y)) {
                return false;
            }
            iw->corner_press = true;
            iw->corner_press_tick = sc_tick_now();
            iw->corner_press_x = event->button.x;
            iw->corner_press_y = event->button.y;
            return true;
        }
        case SDL_EVENT_MOUSE_MOTION:
            if (iw->corner_press) {
                float dx = event->motion.x - iw->corner_press_x;
                float dy = event->motion.y - iw->corner_press_y;
                if (dx * dx + dy * dy > SC_WINDOW_CLICK_MOVE_TOLERANCE
                                      * SC_WINDOW_CLICK_MOVE_TOLERANCE) {
                    iw->corner_press = false;
                }
            }
            // Hovering the margin is not for the device (but a drag that
            // started in the content continues)
            return !event->motion.state
                && !sc_ika_window_is_in_content(iw, event->motion.x,
                                                event->motion.y);
        case SDL_EVENT_MOUSE_WHEEL:
            return !sc_ika_window_is_in_content(iw, event->wheel.mouse_x,
                                                event->wheel.mouse_y);
        case SDL_EVENT_MOUSE_BUTTON_UP: {
            if (!iw->corner_press || event->button.button != SDL_BUTTON_LEFT) {
                return false;
            }
            iw->corner_press = false;
            if (sc_tick_now() - iw->corner_press_tick > SC_WINDOW_CLICK_DELAY) {
                return true;
            }
            SDL_WindowFlags flags = SDL_GetWindowFlags(iw->window);
            if (flags & SDL_WINDOW_FULLSCREEN) {
                if (!SDL_SetWindowFullscreen(iw->window, false)) {
                    LOGW("Could not leave fullscreen: %s", SDL_GetError());
                }
            } else if (flags & SDL_WINDOW_MAXIMIZED) {
                if (!SDL_RestoreWindow(iw->window)) {
                    LOGW("Could not restore window: %s", SDL_GetError());
                }
            }
            return true;
        }
        default:
            return false;
    }
}

void
sc_ika_window_set_border_from_background(struct sc_ika_window *iw, uint8_t r,
                                         uint8_t g, uint8_t b) {
    // A shade apart from the background: lighter on a dark one, darker on a
    // light one
    uint8_t bg[3] = {r, g, b};
    bool dark = 299 * r + 587 * g + 114 * b < 128 * 1000;
    for (unsigned i = 0; i < 3; ++i) {
        int target = dark ? 0xFF : 0x00;
        iw->border_color[i] =
            bg[i] + (target - bg[i]) * SC_WINDOW_BORDER_CONTRAST / 100;
    }
}

void
sc_ika_window_render_border(struct sc_ika_window *iw, SDL_Renderer *renderer) {
    SDL_WindowFlags flags = SDL_GetWindowFlags(iw->window);
    // Trixie.apk: none around a maximized window either, which has the
    // screen's edges, or the panel's, around it
    if (!(flags & SDL_WINDOW_BORDERLESS)
            || (flags & (SDL_WINDOW_FULLSCREEN | SDL_WINDOW_MAXIMIZED))) {
        return;
    }

    SDL_Rect content = sc_ika_window_get_content_pixel_rect(iw);
    if (content.w < 2 * SC_WINDOW_BORDER || content.h < 2 * SC_WINDOW_BORDER) {
        return;
    }

    const float t = SC_WINDOW_BORDER;
    float x = content.x;
    float y = content.y;
    float w = content.w;
    float h = content.h;
    SDL_FRect rects[] = {
        {x, y, w, t},
        {x, y + h - t, w, t},
        {x, y + t, t, h - 2 * t},
        {x + w - t, y + t, t, h - 2 * t},
    };
    // Trixie.apk: under its own title bar the border has the bar's colour,
    // the active one's or the inactive one's, so that the two frame the
    // window as one, as the window manager's borders do
    const uint8_t *color = iw->border_color;
    if (sc_ika_titlebar_enabled(&iw->titlebar)) {
        color = iw->titlebar.color[iw->titlebar.active ? 0 : 1];
    }
    SDL_SetRenderDrawBlendMode(renderer, SDL_BLENDMODE_NONE);
    SDL_SetRenderDrawColor(renderer, color[0], color[1], color[2], 0xFF);
    SDL_RenderFillRects(renderer, rects, ARRAY_LEN(rects));
}

struct sc_size
sc_ika_window_get_windowed_size(struct sc_ika_window *iw,
                                struct sc_size previous) {
    SDL_WindowFlags flags = SDL_GetWindowFlags(iw->window);
    // The compositor chooses the size in these modes, keep the windowed one
    if (flags & (SDL_WINDOW_FULLSCREEN | SDL_WINDOW_MAXIMIZED
                                       | SDL_WINDOW_MINIMIZED)) {
        return previous;
    }

    struct sc_size size = sc_ika_window_get_content_size(iw);
    return size.width && size.height ? size : previous;
}

bool
sc_ika_window_save_state(const char *path, struct sc_size windowed_size,
                         bool fullscreen) {
    if (!windowed_size.width || !windowed_size.height) {
        LOGW("No windowed size, window state not saved");
        return false;
    }

    char *tmp_path;
    if (asprintf(&tmp_path, "%s.tmp.%ld", path, (long) getpid()) == -1) {
        LOG_OOM();
        return false;
    }

    FILE *file = fopen(tmp_path, "w");
    if (!file) {
        LOGW("Could not open %s: %s", tmp_path, strerror(errno));
        free(tmp_path);
        return false;
    }

    bool ok = fprintf(file, "version=1\nwidth=%u\nheight=%u\nfullscreen=%s\n",
                      windowed_size.width, windowed_size.height,
                      fullscreen ? "true" : "false") > 0;
    ok &= fflush(file) == 0;
    ok &= fsync(fileno(file)) == 0;
    ok &= fclose(file) == 0;
    ok = ok && rename(tmp_path, path) == 0;
    if (!ok) {
        LOGW("Could not save window state to %s: %s", path, strerror(errno));
        unlink(tmp_path);
    }
    free(tmp_path);
    return ok;
}
