/*
 * libtrixie-hybris.so: programs that draw with the phone's own driver start
 * without lines about Android libraries that were not found.
 *
 * libhybris loads the driver with Android's linker, rebuilt as a glibc
 * library (/usr/lib/hybris/libhybris/linker/). On Android that linker keeps
 * what went wrong for dlerror(); this one also prints it. A driver looks for
 * libraries it can do without, as Mali's does for libmaliinstr.so, and so
 * does libhybris (libui_compat_layer.so, which Android 8 and newer has), so
 * each program printed a few such lines and then drew as it should.
 *
 * The linker prints with fprintf(), fputs(), fputc() and fwrite(). This
 * library gives the four, and leaves out what the linker writes to the
 * standard error; everything else goes on to glibc's. A driver that does not
 * load is still explained in /run/gpu/test.log: core/gpu's test of it does
 * not load this library.
 *
 * trixie-gles lists it in LD_PRELOAD, after libtrixie-tlspad.so. It links no
 * library, has no thread-local storage, and finds glibc's functions with
 * dlsym().
 *
 * The whole desktop has it, so an Android program started there, as
 * /system/bin/sh, loads it too, with Android's linker and C library. The
 * four have to work there as well (following()).
 */

typedef unsigned long size;
typedef struct stream stream;

struct where {
    const char *file;
    void *base;
    const char *symbol;
    void *address;
};

extern stream *stderr;
extern void *dlsym(void *handle, const char *symbol);
extern int dladdr(const void *address, struct where *where);
extern int vfprintf(stream *to, const char *format, __builtin_va_list values);

#define RTLD_NEXT ((void *) -1l)
/* The same for Android's 32-bit programs, whose -1 is RTLD_DEFAULT */
#define RTLD_NEXT_ANDROID32 ((void *) -2l)
#define EXPORT __attribute__((visibility("default")))

/* Whether what is written to TO by the code at CALLER is the linker's
 * complaint. Only the standard error's writers are looked up. */
static int complaint(stream *to, const void *caller)
{
    static const char folder[] = "/libhybris/linker/";
    struct where where;
    const char *at;
    int i;

    if (to != stderr || !dladdr(caller, &where) || !where.file)
        return 0;
    for (at = where.file; *at; at++) {
        for (i = 0; folder[i] && at[i] == folder[i]; i++)
            ;
        if (!folder[i])
            return 1;
    }
    return 0;
}

/* The C library's function SYMBOL, behind OWN, this library's. In a 32-bit
 * Android program RTLD_NEXT's number asks for the first one there is, which
 * is OWN: calling that would never end. */
static void *following(const char *symbol, void *own)
{
    void *next = dlsym(RTLD_NEXT, symbol);

    if (next == own)
        next = dlsym(RTLD_NEXT_ANDROID32, symbol);
    return next;
}

#define CALLER __builtin_extract_return_addr(__builtin_return_address(0))

EXPORT int fprintf(stream *to, const char *format, ...)
{
    __builtin_va_list values;
    int written;

    if (complaint(to, CALLER))
        return 0;
    __builtin_va_start(values, format);
    written = vfprintf(to, format, values);
    __builtin_va_end(values);
    return written;
}

EXPORT int fputs(const char *text, stream *to)
{
    static int (*next)(const char *, stream *);

    if (complaint(to, CALLER))
        return 0;
    if (!next)
        next = (int (*)(const char *, stream *)) following("fputs", (void *) fputs);
    return next(text, to);
}

EXPORT int fputc(int c, stream *to)
{
    static int (*next)(int, stream *);

    if (complaint(to, CALLER))
        return c;
    if (!next)
        next = (int (*)(int, stream *)) following("fputc", (void *) fputc);
    return next(c, to);
}

EXPORT size fwrite(const void *from, size each, size count, stream *to)
{
    static size (*next)(const void *, size, size, stream *);

    if (complaint(to, CALLER))
        return count;
    if (!next)
        next = (size (*)(const void *, size, size, stream *)) following("fwrite", (void *) fwrite);
    return next(from, each, count, to);
}
