/*
 * libtrixie-h264.so: xrdp's H.264 from the device's own encoder.
 *
 * xrdp encodes what a computer that connects sees with x264, on the device's
 * processor. Most phones have an H.264 encoder of their own, which does it
 * in a fraction of the time and power. On the Android side the app runs
 * trixie-h264 (contrib/h264), which tests that encoder at the container's
 * start and leaves /run/trixie-h264/ok when it works; it then encodes for
 * whoever connects to /run/trixie-h264/h264.sock.
 *
 * This library gives the three x264 functions xrdp encodes with. Where the
 * mark is there and the encoder opens at the session's size, an encoder of
 * xrdp's is one of trixie-h264's: each frame goes to it through shared
 * memory, and its H.264 comes back as x264's would. Where not, and from the
 * frame on which trixie-h264 fails, x264 does it, as before: its first frame
 * is a key frame, which the computer takes in place of the stream it had.
 * TRIXIE_H264=x264 in xrdp's environment keeps x264; TRIXIE_H264_DEBUG=1
 * has it say on the standard error why it did not use trixie-h264.
 *
 * With TRIXIE_H264_AHEAD=1 the encoder takes each frame in while it still
 * encodes the one before (trixie-h264's version 2), and xrdp gets a frame's
 * H.264 as it brings the next: the encoder no longer waits while xrdp gets
 * a frame ready, which was a third of the time on a slow device. xrdp sends
 * that H.264 with the next frame's list of changed areas, and nothing for
 * the last frame until another comes, so trixie-xrdp sets it only where the
 * X server's driver makes up for both (xorgxrdp with Trixie.apk's changes,
 * contrib/xorgxrdp): it sends the last frame once more. A frame whose
 * picture is the one before's is not encoded again: it only brings the
 * H.264 of the frame in the encoder.
 *
 * trixie-xrdp names it in LD_PRELOAD for the xrdp that serves other
 * computers. It links no library: what it takes is glibc's and libx264's,
 * which xrdp has. The offsets of x264's structures are those of libx264.so.164
 * (X264_BUILD 164, Debian 13), the one xrdp links: x264_encoder_open_164.
 */

typedef unsigned long ulong;
typedef unsigned int u32;
typedef unsigned char u8;

extern void *dlsym(void *handle, const char *symbol);
extern char *getenv(const char *name);
extern int access(const char *path, int mode);
extern int socket(int domain, int type, int protocol);
extern int connect(int fd, const void *address, u32 size);
extern long sendmsg(int fd, const void *message, int flags);
extern long send(int fd, const void *from, ulong size, int flags);
extern long recv(int fd, void *to, ulong size, int flags);
extern int close(int fd);
extern int memfd_create(const char *name, unsigned flags);
extern int open(const char *path, int flags, ...);
extern int unlink(const char *path);
extern long write(int fd, const void *from, ulong size);
extern int ftruncate(int fd, long size);
extern void *mmap(void *at, ulong size, int protection, int flags, int fd, long offset);
extern int munmap(void *at, ulong size);
extern void *malloc(ulong size);
extern void free(void *p);
extern void *memcpy(void *to, const void *from, ulong size);
extern int memcmp(const void *a, const void *b, ulong size);

#define RTLD_NEXT ((void *) -1l)
#define EXPORT __attribute__((visibility("default")))
#define AF_UNIX 1
#define SOCK_STREAM 1
#define SOCK_CLOEXEC 02000000
#define SOL_SOCKET 1
#define SCM_RIGHTS 1
#define MSG_NOSIGNAL 0x4000
#define MSG_WAITALL 0x100
#define MFD_CLOEXEC 1
#define O_RDWR 2
#define O_CREAT 0100
#define O_EXCL 0200
#define O_CLOEXEC 02000000
#define PROT_READ_WRITE 3
#define MAP_SHARED 1
#define MAP_FAILED ((void *) -1l)

#define SOCKET "/run/trixie-h264/h264.sock"
#define MARK "/run/trixie-h264/ok"
#define MAGIC 0x34363254u /* "T264" */
#define VERSION 1
#define VERSION_AHEAD 2
#define ENCODERS 16 /* xrdp's X264_MAX_ENCODERS */

/* x264_param_t, x264_picture_t and x264_nal_t of X264_BUILD 164. */
#ifdef __aarch64__
#define PARAM_SIZE 1024
#define PARAM_FPS_NUM 920
#define PARAM_FPS_DEN 924
#define PARAM_VBV_MAX 692
#define PICTURE_STRIDE 48
#define PICTURE_PLANE 64
#else
#define PARAM_SIZE 944
#define PARAM_FPS_NUM 864
#define PARAM_FPS_DEN 868
#define PARAM_VBV_MAX 668
#define PICTURE_STRIDE 44
#define PICTURE_PLANE 60
#endif
#define PARAM_WIDTH 28
#define PARAM_HEIGHT 32
#define PICTURE_TYPE 0
#define PICTURE_KEYFRAME 12
#define PICTURE_PTS 16
#define PICTURE_DTS 24
#define X264_TYPE_IDR 1
#define X264_TYPE_P 3
#define NAL_SLICE 1
#define NAL_SLICE_IDR 5

struct nal {
    int ref_idc, type, long_startcode, first_mb, last_mb, payload;
    u8 *p_payload;
    int padding;
};

struct open_req {
    u32 magic, version, width, height, fps_num, fps_den, kbps;
};
struct frame_rep {
    u32 size, flags;
};

#define FRAME_SAME 2 /* a frame_req's flags: the picture is the one before's */

struct hw {
    int sock;
    u8 *shm;
    ulong shm_size;
    int width, height;
    u8 *out;
    ulong out_cap;
    struct nal nal;
    int failed;        /* trixie-h264 has failed: x264 from then on */
    int ahead;         /* frames go in ahead: each one's H.264 comes with the next */
    int waiting;       /* a frame is in the encoder, its H.264 not read yet */
    void *x264;
    u8 param[PARAM_SIZE];
};

static struct hw *ours[ENCODERS];

typedef void *(*open_fn)(void *);
typedef int (*encode_fn)(void *, struct nal **, int *, void *, void *);
typedef void (*close_fn)(void *);

static void *real(const char *name)
{
    return dlsym(RTLD_NEXT, name);
}

static int at(const void *base, int offset)
{
    return *(const int *) ((const u8 *) base + offset);
}

static void zero(void *p, ulong n)
{
    volatile u8 *b = p;
    while (n--)
        *b++ = 0;
}

static int same(const char *a, const char *b)
{
    while (*a && *a == *b)
        a++, b++;
    return *a == *b;
}

static int send_all(int fd, const void *from, ulong n)
{
    while (n) {
        long r = send(fd, from, n, MSG_NOSIGNAL);
        if (r <= 0)
            return -1;
        from = (const u8 *) from + r;
        n -= r;
    }
    return 0;
}

static int recv_all(int fd, void *to, ulong n)
{
    while (n) {
        long r = recv(fd, to, n, MSG_WAITALL);
        if (r <= 0)
            return -1;
        to = (u8 *) to + r;
        n -= r;
    }
    return 0;
}

static void say(const char *why)
{
    const char *debug = getenv("TRIXIE_H264_DEBUG");
    ulong n = 0;
    if (!debug || !*debug || same(debug, "0"))
        return;
    while (why[n])
        n++;
    write(2, "libtrixie-h264: ", 16);
    write(2, why, n);
    write(2, "\n", 1);
}

/*
 * Memory to share with trixie-h264: memfd, or, on a kernel older than 3.17,
 * which has none, a file in /dev/shm or /tmp that is gone as soon as it is
 * made, named after the encoder's own address.
 */
static int shared(ulong size, const void *seed)
{
    static const char *dirs[] = { "/dev/shm/.trixie-h264-", "/tmp/.trixie-h264-" };
    int fd = memfd_create("trixie-h264", MFD_CLOEXEC), d;
    for (d = 0; fd < 0 && d < 2; d++) {
        char path[64];
        ulong v = (ulong) seed;
        int i = 0, k;
        for (k = 0; dirs[d][k]; k++)
            path[i++] = dirs[d][k];
        for (k = 0; k < (int) sizeof(ulong) * 2; k++, v >>= 4)
            path[i++] = "0123456789abcdef"[v & 15];
        path[i] = 0;
        fd = open(path, O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC, 0600);
        if (fd >= 0)
            unlink(path);
    }
    if (fd < 0) {
        say("no memory to share");
        return -1;
    }
    if (ftruncate(fd, (long) size)) {
        say("the shared memory could not be sized");
        close(fd);
        return -1;
    }
    return fd;
}

static void hw_free(struct hw *h)
{
    if (h->sock >= 0)
        close(h->sock);
    if (h->shm && h->shm != MAP_FAILED)
        munmap(h->shm, h->shm_size);
    free(h->out);
    h->sock = -1;
    h->shm = 0;
    h->out = 0;
    h->out_cap = 0;
}

/* trixie-h264's encoder for these settings, or none. */
static struct hw *hw_open(void *param)
{
    struct {
        unsigned short family;
        char path[108];
    } address;
    struct open_req req;
    struct {
        void *iov_base;
        ulong iov_len;
    } iov;
    struct {
        ulong len;
        int level, type, fd;
    } control;
    struct {
        void *name;
        u32 name_size;
        void *iov;
        ulong iov_count;
        void *control;
        ulong control_size;
        int flags;
    } msg;
    struct hw *h;
    int status, fd, i, version;
    const char *mode = getenv("TRIXIE_H264");
    const char *ahead = getenv("TRIXIE_H264_AHEAD");

    if (mode && same(mode, "x264"))
        return 0;
    if (access(MARK, 0)) {
        say("no " MARK);
        return 0;
    }
    h = malloc(sizeof(*h));
    if (!h)
        return 0;
    zero(h, sizeof(*h));
    h->sock = -1;
    memcpy(h->param, param, PARAM_SIZE);
    h->width = at(param, PARAM_WIDTH);
    h->height = at(param, PARAM_HEIGHT);
    h->shm_size = (ulong) h->width * h->height * 3 / 2;
    fd = shared(h->shm_size, h);
    if (fd < 0)
        goto fail;
    h->shm = mmap(0, h->shm_size, PROT_READ_WRITE, MAP_SHARED, fd, 0);
    if (h->shm == MAP_FAILED) {
        say("the shared memory could not be mapped");
        goto fail_fd;
    }
    /* Ahead where asked for; a trixie-h264 from before that refuses it. */
    version = ahead && same(ahead, "1") ? VERSION_AHEAD : VERSION;
again:
    h->sock = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (h->sock < 0)
        goto fail_fd;
    zero(&address, sizeof(address));
    address.family = AF_UNIX;
    for (i = 0; SOCKET[i]; i++)
        address.path[i] = SOCKET[i];
    if (connect(h->sock, &address, sizeof(address))) {
        say("no connection to " SOCKET);
        goto fail_fd;
    }

    req.magic = MAGIC;
    req.version = version;
    req.width = h->width;
    req.height = h->height;
    req.fps_num = at(param, PARAM_FPS_NUM);
    req.fps_den = at(param, PARAM_FPS_DEN);
    req.kbps = at(param, PARAM_VBV_MAX);
    iov.iov_base = &req;
    iov.iov_len = sizeof(req);
    zero(&control, sizeof(control));
    control.len = (ulong) ((u8 *) &control.fd - (u8 *) &control) + sizeof(int);
    control.level = SOL_SOCKET;
    control.type = SCM_RIGHTS;
    control.fd = fd;
    zero(&msg, sizeof(msg));
    msg.iov = &iov;
    msg.iov_count = 1;
    msg.control = &control;
    msg.control_size = sizeof(control);
    if (sendmsg(h->sock, &msg, MSG_NOSIGNAL) != (long) sizeof(req))
        goto fail_fd;
    if (recv_all(h->sock, &status, sizeof(status)) || status) {
        if (version == VERSION_AHEAD) {
            version = VERSION;
            close(h->sock);
            h->sock = -1;
            goto again;
        }
        say("trixie-h264 could not open its encoder at this size");
        goto fail_fd;
    }
    close(fd);
    h->ahead = version == VERSION_AHEAD;
    for (i = 0; i < ENCODERS; i++)
        if (!ours[i]) {
            ours[i] = h;
            return h;
        }
    goto fail;
fail_fd:
    close(fd);
fail:
    hw_free(h);
    free(h);
    return 0;
}

static struct hw *find(void *handle)
{
    int i;
    for (i = 0; i < ENCODERS; i++)
        if (handle && ours[i] == handle)
            return ours[i];
    return 0;
}

EXPORT void *x264_encoder_open_164(void *param)
{
    open_fn x264_open = (open_fn) real("x264_encoder_open_164");
    struct hw *h = hw_open(param);
    if (h)
        return h;
    return x264_open ? x264_open(param) : 0;
}

/*
 * One frame to trixie-h264, its H.264 back; the size of it, or -1. Ahead, the
 * H.264 is the frame before's, and 0 where the encoder had none. A frame
 * with the picture of the one in the encoder brings that one's H.264 and
 * leaves the encoder empty.
 */
static int hw_encode(struct hw *h, struct nal **nals, int *count, void *in, void *out)
{
    const u8 *y = *(u8 **) ((u8 *) in + PICTURE_PLANE);
    const u8 *uv = *(u8 **) ((u8 *) in + PICTURE_PLANE + sizeof(void *));
    int y_stride = at(in, PICTURE_STRIDE), uv_stride = at(in, PICTURE_STRIDE + 4);
    u8 *to = h->shm;
    struct frame_rep rep;
    u32 flags = 0;
    int row;
    /* the shared memory holds the picture of the frame in the encoder */
    int changed = !h->ahead || !h->waiting;

    for (row = 0; row < h->height; row++, to += h->width, y += y_stride)
        if (changed || memcmp(to, y, h->width)) {
            memcpy(to, y, h->width);
            changed = 1;
        }
    for (row = 0; row < h->height / 2; row++, to += h->width, uv += uv_stride)
        if (changed || memcmp(to, uv, h->width)) {
            memcpy(to, uv, h->width);
            changed = 1;
        }
    if (!changed)
        flags = FRAME_SAME;
    if (send_all(h->sock, &flags, sizeof(flags)))
        return -1;
    if (!changed) {
        h->waiting = 0;
    } else if (h->ahead) {
        /* the encoder has the frame; the frame before's H.264 follows */
        if (recv_all(h->sock, &row, sizeof(row)))
            return -1;
        if (!h->waiting) {
            h->waiting = 1;
            *count = 0;
            return 0;
        }
    }
    if (recv_all(h->sock, &rep, sizeof(rep)) || !rep.size || rep.size > 64u << 20)
        return -1;
    if (rep.size > h->out_cap) {
        free(h->out);
        h->out_cap = (ulong) rep.size * 2;
        h->out = malloc(h->out_cap);
        if (!h->out) {
            h->out_cap = 0;
            return -1;
        }
    }
    if (recv_all(h->sock, h->out, rep.size))
        return -1;
    zero(&h->nal, sizeof(h->nal));
    h->nal.ref_idc = rep.flags & 1 ? 3 : 2;
    h->nal.type = rep.flags & 1 ? NAL_SLICE_IDR : NAL_SLICE;
    h->nal.long_startcode = 1;
    h->nal.payload = (int) rep.size;
    h->nal.p_payload = h->out;
    *nals = &h->nal;
    *count = 1;
    if (out) {
        *(int *) ((u8 *) out + PICTURE_TYPE) = rep.flags & 1 ? X264_TYPE_IDR : X264_TYPE_P;
        *(int *) ((u8 *) out + PICTURE_KEYFRAME) = rep.flags & 1;
        memcpy((u8 *) out + PICTURE_PTS, (u8 *) in + PICTURE_PTS, 8);
        memcpy((u8 *) out + PICTURE_DTS, (u8 *) in + PICTURE_PTS, 8);
    }
    return (int) rep.size;
}

EXPORT int x264_encoder_encode(void *handle, struct nal **nals, int *count, void *in, void *out)
{
    encode_fn x264_encode = (encode_fn) real("x264_encoder_encode");
    struct hw *h = find(handle);
    int size;

    if (!h)
        return x264_encode ? x264_encode(handle, nals, count, in, out) : -1;
    if (!h->failed) {
        if (!in) {
            *count = 0;
            return 0;
        }
        size = hw_encode(h, nals, count, in, out);
        if (size > 0 || (size == 0 && h->ahead))
            return size;
        /* trixie-h264 failed: x264 from here on, from a key frame */
        say("trixie-h264 failed; x264 from here on");
        hw_free(h);
        h->failed = 1;
    }
    if (!h->x264) {
        {
            open_fn x264_open = (open_fn) real("x264_encoder_open_164");
            h->x264 = x264_open ? x264_open(h->param) : 0;
        }
        if (!h->x264)
            return -1;
    }
    return x264_encode ? x264_encode(h->x264, nals, count, in, out) : -1;
}

EXPORT void x264_encoder_close(void *handle)
{
    close_fn x264_close = (close_fn) real("x264_encoder_close");
    struct hw *h = find(handle);
    int i;

    if (!h) {
        if (x264_close && handle)
            x264_close(handle);
        return;
    }
    for (i = 0; i < ENCODERS; i++)
        if (ours[i] == h)
            ours[i] = 0;
    if (h->x264 && x264_close)
        x264_close(h->x264);
    hw_free(h);
    free(h);
}
