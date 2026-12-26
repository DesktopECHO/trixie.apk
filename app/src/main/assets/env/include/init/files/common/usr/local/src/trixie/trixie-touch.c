/*
 * libtrixie-touch.so: a touch in Chromium is a touch alone, a window of
 * Chromium's is drawn as it opens and fits a narrow screen, and its tooltips
 * do not show.
 *
 * As a finger goes down on the desktop's touch screen (contrib/xorgxrdp),
 * the X server sends the window there a mouse move to that place, marked as
 * made up from a touch (XIPointerEmulated), and then the touch. Chromium
 * passes the move on to the page as the mouse's. YouTube's player shows its
 * controls for a mouse that moves, and a tap shows them or, where they are
 * shown, hides them: each tap showed them for a twentieth of a second.
 *
 * Chromium reads the X server's events with libxcb's xcb_poll_for_event()
 * and xcb_poll_for_queued_event(). This library gives both, calls libxcb's
 * and leaves out the moves with that mark. A mouse's own moves do not have
 * it, and Chromium makes the mouse's events a page expects of a tap itself,
 * after the touch.
 *
 * Where Chromium draws through Zink (Mesa's OpenGL on Turnip) without the
 * GPU's timer queries, which trixie-gpu turns off as full screen goes wrong
 * with them, the first picture it makes of each new window is an empty one,
 * and the second is right. A menu has no second until something in it changes: it was open and
 * not to be seen, so its button seemed to need more than one tap. So as a
 * window opens, a thread asks Chromium to draw it again (an Expose event)
 * until there is something in it. It has a connection to the X server of its
 * own, as Chromium counts the requests on its own.
 *
 * Chromium has no switch or policy for its tooltips, a button's and a
 * page's, which come up where the pointer rests. Each is a window with the
 * type _NET_WM_WINDOW_TYPE_TOOLTIP. Chromium sends all it asks of the X
 * server with xcb_send_request(), so this library gives that too: it keeps
 * the windows that get this type in mind, and where Chromium asks to show
 * one, the X server gets a request that does nothing (NoOperation) of the
 * same length, so the count of requests stays right.
 *
 * A window of Chromium's is never narrower than 500 pixels at a scale of 1,
 * and Chromium takes its scale from the desktop's text size (GTK's
 * gtk-xft-dpi, times GTK's own scale). With a larger font size in Android
 * that is more than a phone's screen: at 1.15 on a moto e20, 774 pixels of
 * 720, and the Back button was cut off. Chromium asks GTK for the text size
 * with g_object_get(), as it starts and when the setting changes, so this
 * library gives that too, and answers with no more than fits the screen's
 * short side, as it is without Android's keyboard. Text elsewhere on the
 * desktop keeps its size.
 *
 * /etc/chromium.d/trixie-touch lists it in LD_PRELOAD. Programs that
 * Chromium starts get that list too: in those, every event goes through as
 * it is. It links no library, and finds libxcb's functions with dlsym().
 */

typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;

extern void *dlsym(void *handle, const char *symbol);
extern long readlink(const char *path, char *to, unsigned long size);
extern void free(void *memory);

extern char *getenv(const char *name);
extern int usleep(u32 microseconds);
extern int pthread_create(unsigned long *thread, const void *attributes,
                          void *(*start)(void *), void *argument);
extern int pthread_detach(unsigned long thread);

#define RTLD_DEFAULT ((void *) 0)
#define RTLD_NEXT ((void *) -1l)
#define EXPORT __attribute__((visibility("default")))

/* An event of the X Input extension, as libxcb gives it: it puts the whole
 * sequence number after the first 32 bytes. */
struct event {
    u8 type, extension;
    u16 sequence;
    u32 length;
    u16 kind, device;
    u32 time, detail, root, window, child;
    u32 full_sequence;
    u32 root_x, root_y, x, y;
    u16 buttons, valuators, source, pad;
    u32 flags;
};

#define GENERIC_EVENT 35            /* XCB_GE_GENERIC */
#define MOTION 6                    /* XI_Motion */
#define POINTER_EMULATED (1u << 16) /* XIPointerEmulated */
/* what of it follows the 32 bytes every event has, in units of 4 */
#define MORE ((sizeof(struct event) - 36) / 4)

/* The events and replies of the X server the repaint needs. */
struct map_event {
    u8 type, pad;
    u16 sequence;
    u32 event, window;
    u8 override_redirect;
};

struct expose_event {
    u8 type, pad;
    u16 sequence;
    u32 window;
    u16 x, y, width, height, count, rest[7];
};

struct geometry {
    u8 type, depth;
    u16 sequence;
    u32 length, root;
    u16 x, y, width, height;
};

struct image {
    u8 type, depth;
    u16 sequence;
    u32 length, visual, rest[5];
    u32 pixels[];
};

struct cookie {
    u32 sequence;
};

/* xcb_screen_iterator_t; a screen starts with its root window. */
struct screens {
    const u32 *root;
    int left, index;
};

#define EXPOSE 12
#define MAP_NOTIFY 19
#define EXPOSURE_MASK (1u << 15)
#define Z_PIXMAP 2

typedef struct event *(*reader)(void *connection);

/* Whether this program is Chromium: 1, or 2 where it is another. */
static int program;

static int in_chromium(void)
{
    static const char name[] = "/chromium";
    char path[256];
    long size, i, n;

    if (!program) {
        size = readlink("/proc/self/exe", path, sizeof(path));
        n = sizeof(name) - 1;
        for (i = 0; i < n && size >= n && path[size - n + i] == name[i]; i++)
            ;
        program = i == n ? 1 : 2;
    }
    return program == 1;
}

/* Whether WINDOW, of this size, has a picture: most of its middle row. 1 or
 * 0, and -1 where the X server does not say. */
static int drawn(void *x, u32 window, struct geometry *size)
{
    static struct cookie (*get)(void *, u8, u32, u16, u16, u16, u16, u32);
    static struct image *(*reply)(void *, struct cookie, void *);
    struct image *image;
    u32 i, full = 0;

    if (!get)
        get = dlsym(RTLD_DEFAULT, "xcb_get_image");
    if (!reply)
        reply = dlsym(RTLD_DEFAULT, "xcb_get_image_reply");
    if (!get || !reply)
        return -1;
    image = reply(x, get(x, Z_PIXMAP, window, 0, size->height / 2, size->width, 1, ~0u), 0);
    if (!image)
        return -1;
    for (i = 0; i < size->width && i < image->length; i++)
        full += !!(image->pixels[i] >> 24);
    free(image);
    return full > size->width / 2u;
}

/* Asks Chromium to draw a window that opened until it has a picture. The
 * first request is early enough that the second picture comes as the empty
 * one would have: 80 ms after the window, on a Razer Phone 2, which took
 * 150 for the first. Then every 40 ms for half a second, and every 250 for
 * as long as a busy device may take. */
static void *draw_window(void *argument)
{
    void *(*connect)(const char *, int *) = dlsym(RTLD_DEFAULT, "xcb_connect");
    int (*failed)(void *) = dlsym(RTLD_DEFAULT, "xcb_connection_has_error");
    void (*disconnect)(void *) = dlsym(RTLD_DEFAULT, "xcb_disconnect");
    int (*flush)(void *) = dlsym(RTLD_DEFAULT, "xcb_flush");
    struct cookie (*send)(void *, u8, u32, u32, const void *) =
        dlsym(RTLD_DEFAULT, "xcb_send_event");
    struct cookie (*get_size)(void *, u32) = dlsym(RTLD_DEFAULT, "xcb_get_geometry");
    struct geometry *(*size_reply)(void *, struct cookie, void *) =
        dlsym(RTLD_DEFAULT, "xcb_get_geometry_reply");
    u32 window = (u32) (unsigned long) argument;
    struct expose_event expose;
    struct geometry *size;
    void *x;
    int i, is;

    if (!connect || !failed || !disconnect || !flush || !send || !get_size || !size_reply)
        return 0;
    /* field by field: an initializer would call memset() on armhf */
    expose.type = EXPOSE;
    expose.pad = 0;
    expose.sequence = 0;
    expose.window = window;
    expose.x = expose.y = expose.count = 0;
    usleep(60000);
    x = connect(0, 0);
    for (i = 0; !failed(x) && i < 24; i++) {
        usleep(i == 0 ? 20000 : i < 12 ? 40000 : 250000);
        size = size_reply(x, get_size(x, window), 0);
        if (!size)
            break;                      /* the window is gone */
        /* only a window with an alpha channel tells empty from black */
        is = size->depth == 32 ? drawn(x, window, size) : -1;
        expose.width = size->width;
        expose.height = size->height;
        free(size);
        if (is == 1 || (is < 0 && i > 4))
            break;
        send(x, 0, window, EXPOSURE_MASK, &expose);
        flush(x);
    }
    disconnect(x);
    return 0;
}

/* Whether Chromium draws through Zink (/etc/chromium.d/trixie-gpu). */
static int on_zink(void)
{
    const char *driver = getenv("GALLIUM_DRIVER");

    return driver && driver[0] == 'z' && driver[1] == 'i' && driver[2] == 'n' &&
           driver[3] == 'k' && !driver[4];
}

static void opened(struct map_event *event)
{
    unsigned long thread;

    if (event->event == event->window && on_zink() &&
        !pthread_create(&thread, 0, draw_window, (void *) (unsigned long) event->window))
        pthread_detach(thread);
}

static struct event *next(reader *from, const char *name, void *connection)
{
    struct event *event;

    if (!*from)
        *from = (reader) dlsym(RTLD_NEXT, name);
    if (!*from)
        return 0;
    while ((event = (*from)(connection)) && in_chromium() &&
           (event->type & 0x7f) == GENERIC_EVENT && event->kind == MOTION &&
           event->length >= MORE && (event->flags & POINTER_EMULATED))
        free(event);
    if (event && (event->type & 0x7f) == MAP_NOTIFY && in_chromium())
        opened((struct map_event *) event);
    return event;
}

EXPORT void *xcb_poll_for_event(void *connection)
{
    static reader from;

    return next(&from, "xcb_poll_for_event", connection);
}

EXPORT void *xcb_poll_for_queued_event(void *connection)
{
    static reader from;

    return next(&from, "xcb_poll_for_queued_event", connection);
}

/* A part of a request, and what xcb_send_request() is told of one. */
struct part {
    void *base;
    unsigned long size;
};

struct request {
    unsigned long parts;
    void *extension;
    u8 opcode, no_reply;
};

struct atom {
    u8 type, pad;
    u16 sequence;
    u32 length, atom;
};

#define MAP_WINDOW 8
#define CHANGE_PROPERTY 18
#define NO_OPERATION 127
#define ATOM 4
#define RAW 2                       /* XCB_REQUEST_RAW */

static u32 window_type, tooltip_type;

/* The numbers of the two names, asked on a connection of its own, as
 * Chromium counts the requests on its own. */
static void ask_atoms(void)
{
    static const char type[] = "_NET_WM_WINDOW_TYPE", tip[] = "_NET_WM_WINDOW_TYPE_TOOLTIP";
    void *(*connect)(const char *, int *) = dlsym(RTLD_DEFAULT, "xcb_connect");
    int (*failed)(void *) = dlsym(RTLD_DEFAULT, "xcb_connection_has_error");
    void (*disconnect)(void *) = dlsym(RTLD_DEFAULT, "xcb_disconnect");
    struct cookie (*ask)(void *, u8, u16, const char *) = dlsym(RTLD_DEFAULT, "xcb_intern_atom");
    struct atom *(*answer)(void *, struct cookie, void *) =
        dlsym(RTLD_DEFAULT, "xcb_intern_atom_reply");
    struct atom *atom;
    void *x;

    if (!connect || !failed || !disconnect || !ask || !answer)
        return;
    x = connect(0, 0);
    if (!failed(x)) {
        atom = answer(x, ask(x, 0, sizeof(type) - 1, type), 0);
        if (atom)
            window_type = atom->atom;
        free(atom);
        atom = answer(x, ask(x, 0, sizeof(tip) - 1, tip), 0);
        if (atom)
            tooltip_type = atom->atom;
        free(atom);
    }
    disconnect(x);
}

/* The 4 bytes at AT, a multiple of 4, of a request in COUNT parts; 0 where
 * it has none there. */
static u32 word(const struct part *part, unsigned long count, unsigned long at)
{
    const u8 *b;

    for (; count; count--, part++) {
        if (at < part->size) {
            if (part->size - at < 4)
                return 0;
            b = (const u8 *) part->base + at;
            return b[0] | b[1] << 8 | b[2] << 16 | (u32) b[3] << 24;
        }
        at -= part->size;
    }
    return 0;
}

/* Whether the request shows a tooltip. */
static int shows_tooltip(const struct part *part, unsigned long count)
{
    static u32 tooltips[16];
    static u32 last;
    static int asked;
    u32 window = word(part, count, 4);
    int i;

    switch (*(const u8 *) part->base) {
    case CHANGE_PROPERTY:
        /* window, property, type, format, number of values, the first */
        if (word(part, count, 12) != ATOM || !word(part, count, 20))
            return 0;
        if (!asked) {
            asked = 1;
            ask_atoms();
        }
        if (!tooltip_type || word(part, count, 8) != window_type ||
            word(part, count, 24) != tooltip_type)
            return 0;
        tooltips[__atomic_fetch_add(&last, 1, __ATOMIC_RELAXED) & 15] = window;
        return 0;
    case MAP_WINDOW:
        for (i = 0; window && i < 16; i++)
            if (tooltips[i] == window)
                return 1;
    }
    return 0;
}

EXPORT u32 xcb_send_request(void *connection, int flags, struct part *part,
                            const struct request *request)
{
    static u32 (*send)(void *, int, struct part *, const struct request *);
    u8 *opcode;
    u32 sequence;

    if (!send)
        send = dlsym(RTLD_NEXT, "xcb_send_request");
    if (!send)
        return 0;
    /* Chromium's own are whole, first byte and all (XCB_REQUEST_RAW);
     * those of libxcb's functions are not, and none of them is looked at. */
    if (!(flags & RAW) || !request->parts || part->size < 4 || !in_chromium() ||
        !shows_tooltip(part, request->parts))
        return send(connection, flags, part, request);
    opcode = part->base;
    *opcode = NO_OPERATION;
    sequence = send(connection, flags, part, request);
    *opcode = MAP_WINDOW;
    return sequence;
}

/* The narrowest window of Chromium's at a scale of 1, with some room for how
 * it rounds, and the text size that is a scale of 1, as GTK counts it. */
#define NARROWEST 504
#define TEXT_AT_1 (96 * 1024)

/* The screen's short side in pixels, asked on a connection of its own; 0
 * where the X server does not say. Android's keyboard takes its room from the
 * screen's height, and across a wide screen it leaves less than the short
 * side: a screen as wide as the one before and less high is that, and its
 * short side stays the one before. */
static u32 short_side(void)
{
    static u32 width_before, side_before;
    void *(*connect)(const char *, int *) = dlsym(RTLD_DEFAULT, "xcb_connect");
    int (*failed)(void *) = dlsym(RTLD_DEFAULT, "xcb_connection_has_error");
    void (*disconnect)(void *) = dlsym(RTLD_DEFAULT, "xcb_disconnect");
    const u8 *(*get_setup)(void *) = dlsym(RTLD_DEFAULT, "xcb_get_setup");
    struct screens (*get_screens)(const u8 *) =
        dlsym(RTLD_DEFAULT, "xcb_setup_roots_iterator");
    struct cookie (*get_size)(void *, u32) = dlsym(RTLD_DEFAULT, "xcb_get_geometry");
    struct geometry *(*size_reply)(void *, struct cookie, void *) =
        dlsym(RTLD_DEFAULT, "xcb_get_geometry_reply");
    struct geometry *size;
    struct screens screens;
    u32 side = 0;
    void *x;

    if (!connect || !failed || !disconnect || !get_setup || !get_screens || !get_size ||
        !size_reply)
        return 0;
    x = connect(0, 0);
    if (!failed(x)) {
        screens = get_screens(get_setup(x));
        size = screens.root ? size_reply(x, get_size(x, *screens.root), 0) : 0;
        if (size) {
            side = size->width < size->height ? size->width : size->height;
            if (size->width == width_before && side < side_before)
                side = side_before;
            width_before = size->width;
            side_before = side;
        }
        free(size);
    }
    disconnect(x);
    return side;
}

/* GTK's whole-number scale; 1 where it does not say. */
static int gtk_scale(void)
{
    void *(*get_display)(void) = dlsym(RTLD_DEFAULT, "gdk_display_get_default");
    void *(*get_monitor)(void *, int) = dlsym(RTLD_DEFAULT, "gdk_display_get_monitor");
    int (*get_scale)(void *) = dlsym(RTLD_DEFAULT, "gdk_monitor_get_scale_factor");
    void *display, *monitor;
    int scale = 0;

    if (get_display && get_monitor && get_scale && (display = get_display()) &&
        (monitor = get_monitor(display, 0)))
        scale = get_scale(monitor);
    return scale > 0 ? scale : 1;
}

/* The text size Chromium gets for the desktop's: the same, or the largest
 * its windows fit the screen with. */
static int fitting(int text)
{
    u32 side = short_side(), scale = gtk_scale(), most;

    /* no division: armhf has it in a library */
    for (most = 0; side >= scale; side -= scale)
        most += TEXT_AT_1 / NARROWEST;
    return most && (u32) text > most ? (int) most : text;
}

static int is_text_size(const char *name)
{
    static const char text_size[] = "gtk-xft-dpi";
    u32 i;

    for (i = 0; name && i < sizeof(text_size) && name[i] == text_size[i]; i++)
        ;
    return i == sizeof(text_size);
}

EXPORT void g_object_get(void *object, const char *name, ...)
{
    static void (*get)(void *, const char *, __builtin_va_list);
    __builtin_va_list list;
    int *text;

    if (!get)
        get = dlsym(RTLD_DEFAULT, "g_object_get_valist");
    if (!get)
        return;
    __builtin_va_start(list, name);
    get(object, name, list);
    __builtin_va_end(list);
    if (!is_text_size(name) || !in_chromium())
        return;
    __builtin_va_start(list, name);
    text = __builtin_va_arg(list, int *);
    if (text && *text > 0)              /* -1: GTK's default */
        *text = fitting(*text);
    __builtin_va_end(list);
}
