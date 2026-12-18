/*
 * libtrixie-clip.so: every program that asks for the clipboard is answered.
 *
 * In the desktop Android's clipboard is xrdp-chansrv's: what a program copies
 * goes to Android, and from then on xrdp-chansrv owns the selection and asks
 * Android for its text each time a program wants it. It keeps the request it
 * is working on in one place. A second one that came before Android's answer
 * to the first took that place: both answers went to the second program, and
 * the first waited for one that never came. Chromium waits with its address
 * bar's right-click menu, which has "Paste and go to" with the clipboard's
 * text, and showed it no more.
 *
 * So xrdp-chansrv gets one request at a time here. It reads the X server's
 * events with XNextEvent() and answers with XSendEvent(). This library gives
 * both and calls libX11's: a request that comes while another waits is kept,
 * and goes back to the X server, to come again, once that one is answered. A
 * request that has no answer after three seconds is refused as the next one
 * comes, so that one lost answer does not hold back the rest.
 *
 * sesman.ini's [SessionVariables] name it in LD_PRELOAD (deploy.sh), the one
 * way to xrdp-chansrv's environment. The session's other programs get that
 * too, and as one of them starts with it, it takes the variable away again.
 * It links no library, and finds libX11's functions with dlsym().
 */

typedef unsigned long ulong;

extern void *dlsym(void *handle, const char *symbol);
extern long readlink(const char *path, char *to, ulong size);
extern char *getenv(const char *name);
extern int unsetenv(const char *name);
extern int clock_gettime(int clock, long *seconds_and_nanoseconds);

#define RTLD_NEXT ((void *) -1l)
#define EXPORT __attribute__((visibility("default")))
#define CLOCK_MONOTONIC 1

#define NO_EXPOSE 14            /* an event xrdp-chansrv has no use for */
#define SELECTION_REQUEST 30
#define SELECTION_NOTIFY 31

#define KEPT 32                 /* requests kept, at most */
#define PATIENCE 3              /* seconds */

/* libX11's XSelectionRequestEvent and XSelectionEvent. */
struct request {
    int type;
    ulong serial;
    int sent;
    void *display;
    ulong owner, requestor, selection, target, property, time;
};

struct notify {
    int type;
    ulong serial;
    int sent;
    void *display;
    ulong requestor, selection, target, property, time;
};

union event {
    int type;
    struct request request;
    struct notify notify;
    long size[24];
};

typedef int (*sender)(void *display, ulong window, int propagate, long mask, union event *event);

static int here;                        /* whether this is xrdp-chansrv */
static struct request now;              /* the request it works on */
static int busy;
static long since;
static struct request kept[KEPT];
static unsigned first, count;

__attribute__((constructor)) static void start(void)
{
    static const char name[] = "/xrdp-chansrv";
    static const char library[] = "/usr/local/lib/libtrixie-clip.so";
    const char *list = getenv("LD_PRELOAD");
    char path[256];
    long size = readlink("/proc/self/exe", path, sizeof(path));
    long n = sizeof(name) - 1, i;

    for (i = 0; i < n && size >= n && path[size - n + i] == name[i]; i++)
        ;
    here = i == n;
    for (i = 0; list && library[i] && list[i] == library[i]; i++)
        ;
    if (list && !library[i] && !list[i])
        unsetenv("LD_PRELOAD");
}

static long seconds(void)
{
    long time[2] = { 0, 0 };

    clock_gettime(CLOCK_MONOTONIC, time);
    return time[0];
}

static int send(void *display, ulong window, int propagate, long mask, union event *event)
{
    static sender next;

    if (!next)
        next = (sender) dlsym(RTLD_NEXT, "XSendEvent");
    return next ? next(display, window, propagate, mask, event) : 0;
}

/* Tells the program that made REQUEST that it gets nothing. */
static void refuse(const struct request *request)
{
    union event no;
    unsigned i;

    for (i = 0; i < sizeof(no.size) / sizeof(no.size[0]); i++)
        ((volatile long *) no.size)[i] = 0;
    no.notify.type = SELECTION_NOTIFY;
    no.notify.sent = 1;
    no.notify.display = request->display;
    no.notify.requestor = request->requestor;
    no.notify.selection = request->selection;
    no.notify.target = request->target;
    no.notify.time = request->time;
    send(request->display, request->requestor, 0, 0, &no);
}

EXPORT int XNextEvent(void *display, union event *event)
{
    static int (*next)(void *, union event *);
    int result;

    if (!next)
        next = (int (*)(void *, union event *)) dlsym(RTLD_NEXT, "XNextEvent");
    if (!next)
        return 0;
    result = next(display, event);
    if (!here || event->type != SELECTION_REQUEST)
        return result;
    if (busy && seconds() - since <= PATIENCE) {
        if (count < KEPT)
            kept[(first + count++) % KEPT] = event->request;
        else
            refuse(&event->request);
        event->type = NO_EXPOSE;
        return result;
    }
    if (busy)
        refuse(&now);
    now = event->request;
    busy = 1;
    since = seconds();
    return result;
}

EXPORT int XSendEvent(void *display, ulong window, int propagate, long mask, union event *event)
{
    int result = send(display, window, propagate, mask, event);
    union event again;
    unsigned i;

    if (!here || !busy || event->type != SELECTION_NOTIFY ||
        event->notify.requestor != now.requestor || event->notify.target != now.target ||
        event->notify.selection != now.selection || event->notify.time != now.time)
        return result;
    busy = 0;
    if (count) {
        for (i = 0; i < sizeof(again.size) / sizeof(again.size[0]); i++)
            ((volatile long *) again.size)[i] = 0;
        again.request = kept[first];
        first = (first + 1) % KEPT;
        count--;
        send(display, again.request.owner, 0, 0, &again);
    }
    return result;
}
