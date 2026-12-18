/*
 * libtrixie-touch.so: a touch in Chromium is a touch alone, and a window of
 * Chromium's is drawn as it opens.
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
