/*
 * trixie-h264: the device's own H.264 encoder, for the container's RDP
 * server.
 *
 *   trixie-h264 test
 *       finds the device's hardware H.264 encoders (Android's codec lists),
 *       encodes a short scrolling picture with each, prints the name of the
 *       fastest that does it well and ends with 0, or ends with 1; what it
 *       found of each goes to the standard error.
 *   trixie-h264 serve SOCKET NAME
 *       encodes with encoder NAME for whoever connects to SOCKET.
 *
 * A client (libtrixie-h264.so in xrdp) sends a struct open_req with the file
 * descriptor of memory it shares (SCM_RIGHTS), WIDTH x HEIGHT of NV12, and
 * gets an int32: 0, or the encoder could not be opened. Then, for each frame
 * it has put in that memory, a struct frame_req, and back a struct
 * frame_rep and the frame's H.264, Annex B, with the encoder's SPS and PPS
 * before each key frame. One frame in, one out: an RDP server sends each
 * frame as it is made.
 *
 * That is version 1 in open_req. With version 2 the encoder takes a frame in
 * while it still encodes the one before: for each frame_req the client gets
 * an int32, 0, as soon as the encoder has the frame (the shared memory is
 * the client's again), and then, from the second frame on, the frame_rep and
 * H.264 of the frame before. The encoder, which was idle while the client
 * got its next frame ready and brought it over, now works all the time; the
 * client sees each frame's H.264 a frame late. A frame_req with flags 2
 * brings no picture: its answer is the frame_rep and H.264 of the frame in
 * the encoder, with no int32 before them, and the next frame is a first one
 * again.
 *
 * Built with the NDK for Android 5.0 (API 21) and newer (build.sh); what
 * newer Androids have is looked up with dlsym().
 */

#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>
#include <pthread.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define MAGIC 0x34363254u /* "T264" */
#define VERSION 1
#define VERSION_AHEAD 2

struct open_req {
    uint32_t magic, version, width, height, fps_num, fps_den, kbps;
};
struct frame_req {
    uint32_t flags; /* 1: make it a key frame; 2 (version 2): no picture, see above */
};
struct frame_rep {
    uint32_t size, flags; /* flags 1: a key frame */
};

#define NV12 21 /* COLOR_FormatYUV420SemiPlanar */
#define MIME "video/avc"

/* What newer Androids have. */
static const char *(*codec_name)(AMediaCodec *, char **);       /* 28 */
static void (*codec_name_free)(AMediaCodec *, char *);          /* 28 */
static AMediaFormat *(*input_format)(AMediaCodec *);            /* 28 */
static media_status_t (*set_parameters)(AMediaCodec *, const AMediaFormat *); /* 26 */
static void (*set_float)(AMediaFormat *, const char *, float);  /* 28 */

static void lookups(void)
{
    void *m = dlopen("libmediandk.so", RTLD_NOW);
    if (!m)
        return;
    codec_name = (const char *(*)(AMediaCodec *, char **)) dlsym(m, "AMediaCodec_getName");
    codec_name_free = (void (*)(AMediaCodec *, char *)) dlsym(m, "AMediaCodec_releaseName");
    input_format = (AMediaFormat *(*)(AMediaCodec *)) dlsym(m, "AMediaCodec_getInputFormat");
    set_parameters = (media_status_t (*)(AMediaCodec *, const AMediaFormat *)) dlsym(m, "AMediaCodec_setParameters");
    set_float = (void (*)(AMediaFormat *, const char *, float)) dlsym(m, "AMediaFormat_setFloat");
}

/*
 * A program of its own, not an app, has no binder thread pool, and the
 * codec's answers never come without one: start it, from libbinder.
 * ProcessState::self() gives back an sp<>, which on arm64 comes back
 * through x8.
 */
static void binder_pool(void)
{
    static void *sp;
    void *h = dlopen("libbinder.so", RTLD_NOW);
    void (*self)(void **), (*start)(void *);
    if (!h)
        return;
    self = (void (*)(void **)) dlsym(h, "_ZN7android12ProcessState4selfEv");
    start = (void (*)(void *)) dlsym(h, "_ZN7android12ProcessState15startThreadPoolEv");
    if (!self || !start)
        return;
#ifdef __aarch64__
    register void *x8 __asm__("x8") = &sp;
    __asm__ volatile("blr %1" : "+r"(x8) : "r"(self)
                     : "x0", "x1", "x2", "x3", "x4", "x5", "x6", "x7", "x9", "x10", "x11",
                       "x12", "x13", "x14", "x15", "x16", "x17", "x30", "memory", "cc");
#else
    self(&sp);
#endif
    if (sp)
        start(sp);
}

static double now_ms(void)
{
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1e3 + t.tv_nsec / 1e6;
}

/* ---- the encoder ---- */

struct enc {
    AMediaCodec *codec;
    int width, height, stride, slice;
    int64_t pts, step;
    uint8_t *config; /* SPS and PPS */
    size_t config_size;
    uint8_t *out;
    size_t out_size, out_cap;
};

/* Software encoders are no gain over the container's own x264. */
static int software(const char *name)
{
    return !strncmp(name, "OMX.google.", 11) || !strncmp(name, "c2.android.", 11) ||
           strstr(name, "ffmpeg") || strstr(name, ".sw.") || strstr(name, "secure");
}

static AMediaCodec *open_codec(const char *name, int width, int height, int fps,
                               int bitrate, int tuned, int baseline)
{
    AMediaCodec *codec = AMediaCodec_createCodecByName(name);
    AMediaFormat *f;
    media_status_t r;
    if (!codec)
        return NULL;
    f = AMediaFormat_new();
    AMediaFormat_setString(f, AMEDIAFORMAT_KEY_MIME, MIME);
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_WIDTH, width);
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_HEIGHT, height);
    AMediaFormat_setInt32(f, "stride", width);
    AMediaFormat_setInt32(f, "slice-height", height);
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_COLOR_FORMAT, NV12);
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_BIT_RATE, bitrate);
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_FRAME_RATE, fps);
    /* A remote desktop asks for no key frames but the first. */
    AMediaFormat_setInt32(f, AMEDIAFORMAT_KEY_I_FRAME_INTERVAL, 60);
    AMediaFormat_setInt32(f, "priority", 0); /* real time */
    /*
     * Constrained Baseline, as xrdp's x264 makes: a Snapdragon's encoder
     * makes High otherwise, which Windows App on a Mac ended the connection
     * at.
     */
    if (baseline) {
        AMediaFormat_setInt32(f, "profile", 0x10000); /* AVCProfileConstrainedBaseline */
        AMediaFormat_setInt32(f, "level", 0x1000);    /* AVCLevel41 */
    }
    if (tuned) {
        /*
         * Each frame out as soon as it is in, at full speed: without these
         * a Snapdragon 480's encoder took 60 to 97 ms a frame, with them 28.
         */
        AMediaFormat_setInt32(f, "latency", 1);
        AMediaFormat_setInt32(f, "low-latency", 1);
        AMediaFormat_setInt32(f, "bitrate-mode", 2); /* constant */
        if (set_float)
            set_float(f, "operating-rate", 240);
        else
            AMediaFormat_setInt32(f, "operating-rate", 240);
    }
    r = AMediaCodec_configure(codec, f, NULL, NULL, AMEDIACODEC_CONFIGURE_FLAG_ENCODE);
    AMediaFormat_delete(f);
    if (r == AMEDIA_OK && AMediaCodec_start(codec) == AMEDIA_OK)
        return codec;
    AMediaCodec_delete(codec);
    return NULL;
}

static void enc_close(struct enc *e)
{
    if (e->codec) {
        AMediaCodec_stop(e->codec);
        AMediaCodec_delete(e->codec);
    }
    free(e->config);
    free(e->out);
    free(e);
}

/*
 * Opens NAME for frames at FPS. RATE, where above FPS, is the frame rate the
 * encoder is told of, with the bitrate raised to match: a Snapdragon 845's
 * encoder (Razer Phone 2) paces itself by the frame rate, and took 44 ms a
 * frame told of 30, 22 told of 60.
 */
static struct enc *enc_open(const char *name, int width, int height, int fps, int rate,
                            int bitrate)
{
    struct enc *e = calloc(1, sizeof(*e));
    int told = rate > fps ? rate : fps;
    long bits = (long) bitrate * told / fps;
    if (!e)
        return NULL;
    if (bits > 80000000)
        bits = 80000000;
    e->codec = open_codec(name, width, height, told, (int) bits, 1, 1);
    if (!e->codec)
        e->codec = open_codec(name, width, height, told, (int) bits, 0, 1);
    if (!e->codec)
        e->codec = open_codec(name, width, height, told, (int) bits, 1, 0);
    if (!e->codec)
        e->codec = open_codec(name, width, height, told, (int) bits, 0, 0);
    if (!e->codec) {
        free(e);
        return NULL;
    }
    e->width = width;
    e->height = height;
    e->stride = width;
    e->slice = height;
    if (input_format) {
        AMediaFormat *f = input_format(e->codec);
        int32_t v;
        if (f) {
            if (AMediaFormat_getInt32(f, "stride", &v) && v >= width)
                e->stride = v;
            if (AMediaFormat_getInt32(f, "slice-height", &v) && v >= height)
                e->slice = v;
            AMediaFormat_delete(f);
        }
    }
    e->step = 1000000 / (fps > 0 ? fps : 30);
    return e;
}

static int keep(uint8_t **to, size_t *size, size_t *cap, const uint8_t *from, size_t n)
{
    if (*size + n > *cap) {
        size_t c = (*size + n) * 2;
        uint8_t *p = realloc(*to, c);
        if (!p)
            return -1;
        *to = p;
        *cap = c;
    }
    memcpy(*to + *size, from, n);
    *size += n;
    return 0;
}

/*
 * The length without the zero bytes at the end, which no NAL unit ends in.
 * A Snapdragon 845's encoder (Razer Phone 2) fills each frame up to a
 * multiple of 16 bytes with them, and Windows App on a Mac crashed at one.
 */
static size_t no_zeros(const uint8_t *p, size_t n)
{
    while (n && !p[n - 1])
        n--;
    return n;
}

/* The type of the first NAL unit, after its start code. */
static int first_nal(const uint8_t *p, size_t n)
{
    if (n > 4 && !p[0] && !p[1] && !p[2] && p[3] == 1)
        return p[4] & 31;
    if (n > 3 && !p[0] && !p[1] && p[2] == 1)
        return p[3] & 31;
    return -1;
}

/*
 * Encodes one NV12 frame (y: width x height, uv after it, both with rows of
 * width). Leaves the H.264 in e->out; gives back 1 for a key frame, 0 for
 * another, -1 when the encoder failed.
 */
/* A frame into the encoder. 0, or -1. */
static int enc_put(struct enc *e, const uint8_t *y, const uint8_t *uv, int key)
{
    ssize_t i;
    size_t cap, need;
    uint8_t *b;
    int row;

    if (key && e->pts && set_parameters) {
        AMediaFormat *f = AMediaFormat_new();
        AMediaFormat_setInt32(f, "request-sync", 0);
        set_parameters(e->codec, f);
        AMediaFormat_delete(f);
    }
    i = AMediaCodec_dequeueInputBuffer(e->codec, 500000);
    if (i < 0)
        return -1;
    b = AMediaCodec_getInputBuffer(e->codec, i, &cap);
    need = (size_t) e->stride * e->slice + (size_t) e->stride * (e->height / 2 - 1) + e->width;
    if (!b || cap < need)
        return -1;
    for (row = 0; row < e->height; row++)
        memcpy(b + (size_t) row * e->stride, y + (size_t) row * e->width, e->width);
    for (row = 0; row < e->height / 2; row++)
        memcpy(b + (size_t) e->stride * e->slice + (size_t) row * e->stride,
               uv + (size_t) row * e->width, e->width);
    need = (size_t) e->stride * e->slice * 3 / 2;
    if (AMediaCodec_queueInputBuffer(e->codec, i, 0, need < cap ? need : cap, e->pts, 0) != AMEDIA_OK)
        return -1;
    e->pts += e->step;
    return 0;
}

/*
 * The H.264 of the oldest frame in the encoder, to e->out: whether it is a
 * key frame, or -1.
 */
static int enc_get(struct enc *e)
{
    ssize_t i;
    size_t cap, cfg_cap = e->config_size;
    uint8_t *b;
    double end;

    e->out_size = 0;
    end = now_ms() + 2000;
    while (now_ms() < end) {
        AMediaCodecBufferInfo info;
        i = AMediaCodec_dequeueOutputBuffer(e->codec, &info, 20000);
        if (i == AMEDIACODEC_INFO_TRY_AGAIN_LATER || i == AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED ||
            i == AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED)
            continue;
        if (i < 0)
            return -1;
        b = AMediaCodec_getOutputBuffer(e->codec, i, &cap);
        if (b && info.size > 0) {
            const uint8_t *p = b + info.offset;
            size_t n = no_zeros(p, info.size);
            if (!n) {
                /* nothing but zeros: not a frame */
            } else if (info.flags & AMEDIACODEC_BUFFER_FLAG_CODEC_CONFIG) {
                e->config_size = 0;
                keep(&e->config, &e->config_size, &cfg_cap, p, n);
            } else {
                int is_key = info.flags & 1; /* BUFFER_FLAG_KEY_FRAME */
                int ok = 0;
                if (is_key && first_nal(p, n) != 7 && e->config_size)
                    ok = keep(&e->out, &e->out_size, &e->out_cap, e->config, e->config_size);
                if (!ok)
                    ok = keep(&e->out, &e->out_size, &e->out_cap, p, n);
                AMediaCodec_releaseOutputBuffer(e->codec, i, false);
                return ok ? -1 : is_key;
            }
        }
        AMediaCodec_releaseOutputBuffer(e->codec, i, false);
    }
    return -1;
}

static int enc_frame(struct enc *e, const uint8_t *y, const uint8_t *uv, int key)
{
    if (enc_put(e, y, uv, key))
        return -1;
    return enc_get(e);
}

/* ---- which encoders the device has ---- */

#define MAX_NAMES 16
static char names[MAX_NAMES][96];
static int name_count;

static void add_name(const char *name, size_t n)
{
    int i;
    if (!n || n >= sizeof(names[0]) || name_count == MAX_NAMES)
        return;
    for (i = 0; i < name_count; i++)
        if (strlen(names[i]) == n && !strncmp(names[i], name, n))
            return;
    memcpy(names[name_count], name, n);
    names[name_count][n] = 0;
    /*
     * Codecs are named OMX.* or c2.*. Android 5.1 gives back a codec for a
     * name it does not have, which crashes at its first use: an RK3288's
     * list has "RkVpuEncoder" beside its OMX.rk.video_encoder.avc.
     */
    if (software(names[name_count]) ||
        (strncmp(names[name_count], "OMX.", 4) && strncmp(names[name_count], "c2.", 3)))
        return;
    name_count++;
}

/* The H.264 encoders in one of Android's media_codecs*.xml. */
static void read_list(const char *path)
{
    FILE *f = fopen(path, "r");
    char *text, *at, *stop;
    long n;
    if (!f)
        return;
    fseek(f, 0, SEEK_END);
    n = ftell(f);
    fseek(f, 0, SEEK_SET);
    text = n > 0 && n < (1 << 22) ? malloc(n + 1) : NULL;
    if (!text || fread(text, 1, n, f) != (size_t) n) {
        free(text);
        fclose(f);
        return;
    }
    fclose(f);
    text[n] = 0;
    at = strstr(text, "<Encoders>");
    stop = at ? strstr(at, "</Encoders>") : NULL;
    while (at && stop && (at = strstr(at + 1, "<MediaCodec")) && at < stop) {
        char *tag_end = strchr(at, '>'), *end, *name, save;
        if (!tag_end)
            break;
        end = tag_end[-1] == '/' ? tag_end : strstr(tag_end, "</MediaCodec>");
        if (!end || end > stop)
            end = stop;
        save = *end;
        *end = 0;
        name = strstr(at, "name=\"");
        if (name && name < tag_end && strstr(at, "\"" MIME "\"")) {
            name += 6;
            add_name(name, strcspn(name, "\""));
        }
        *end = save;
    }
    free(text);
}

static void find_encoders(void)
{
    static const char *dirs[] = { "/odm/etc", "/vendor/etc", "/system/vendor/etc", "/system/etc" };
    unsigned d;
    for (d = 0; d < sizeof(dirs) / sizeof(dirs[0]); d++) {
        DIR *dir = opendir(dirs[d]);
        struct dirent *e;
        char path[512];
        if (!dir)
            continue;
        while ((e = readdir(dir))) {
            size_t n = strlen(e->d_name);
            if (strncmp(e->d_name, "media_codecs", 12) || n < 5 || strcmp(e->d_name + n - 4, ".xml") ||
                strstr(e->d_name, "performance"))
                continue;
            snprintf(path, sizeof(path), "%s/%s", dirs[d], e->d_name);
            read_list(path);
        }
        closedir(dir);
    }
    /* And the one Android itself would take, where it says its name. */
    if (codec_name) {
        AMediaCodec *c = AMediaCodec_createEncoderByType(MIME);
        char *name = NULL;
        if (c) {
            if (codec_name(c, &name) == 0 && name) {
                add_name(name, strlen(name));
                if (codec_name_free)
                    codec_name_free(c, name);
            }
            AMediaCodec_delete(c);
        }
    }
}

/* ---- the test ---- */

/*
 * A page of small marks, scrolled by 8 lines a frame, at the size of a
 * computer's screen, through each encoder found. Of those that give every
 * frame back, the first with its SPS, the fastest is the one, however slow:
 * a hardware encoder that works is used, as it leaves the processor free.
 * Each is tried told of 30 frames a second and told of 60 (enc_open); the
 * answer is NAME@RATE.
 */
static int test(void)
{
    const int width = 1920, height = 1088, frames = 60;
    int best = -1;
    double best_ms = 1e9;
    uint8_t *y = malloc((size_t) width * height * 2), *uv = malloc((size_t) width * height);
    int k;
    if (!y || !uv)
        return 1;
    memset(y, 235, (size_t) width * height * 2);
    memset(uv, 128, (size_t) width * height);
    srand(1);
    for (k = 0; k < width * height / 50; k++) {
        int x = (rand() % (width - 10)) & ~1, row = (rand() % (2 * height - 2)) & ~1;
        memset(y + (size_t) row * width + x, 40 + rand() % 60, 2 + rand() % 7);
        memset(y + (size_t) (row + 1) * width + x, 40 + rand() % 60, 2 + rand() % 7);
        uv[(size_t) row / 2 * width + x] = 60 + rand() % 140;
    }
    find_encoders();
    if (!name_count) {
        fputs("no hardware H.264 encoder\n", stderr);
        return 1;
    }
    for (k = 0; k < 2 * name_count; k++) {
        int n = k / 2, rate = k % 2 ? 60 : 30;
        struct enc *e = enc_open(names[n], width, height, 30, rate, 5000000);
        double worst = 0, total[2] = { 0, 0 }, ms;
        int f, got = 0, sps = 0;
        if (!e) {
            fprintf(stderr, "%s, told of %d a second: does not open\n", names[n], rate);
            continue;
        }
        /* twice, and the better of the two: one alone varied by a tenth */
        for (f = 0; f < 2 * frames; f++) {
            int s = (f * 8) % height;
            double t = now_ms();
            int r = enc_frame(e, y + (size_t) s * width, uv + (size_t) s / 2 * width, 0);
            t = now_ms() - t;
            if (r < 0)
                break;
            if (!f)
                sps = first_nal(e->out, e->out_size) == 7 && r == 1;
            else if (f != frames) {
                total[f > frames] += t;
                if (t > worst)
                    worst = t;
            }
            got++;
        }
        enc_close(e);
        if (got < 2 * frames || !sps) {
            fprintf(stderr, "%s, told of %d a second: %d of %d frames%s\n", names[n], rate, got,
                    2 * frames, sps ? "" : ", no SPS first");
            continue;
        }
        ms = (total[0] < total[1] ? total[0] : total[1]) / (frames - 1);
        fprintf(stderr, "%s, told of %d a second: %.1f ms a frame, at worst %.0f\n", names[n], rate,
                ms, worst);
        if (ms < best_ms) {
            best = k;
            best_ms = ms;
        }
    }
    if (best < 0)
        return 1;
    printf("%s@%d\n", names[best / 2], best % 2 ? 60 : 30);
    return 0;
}

/* ---- the server ---- */

static int read_all(int fd, void *to, size_t n)
{
    while (n) {
        ssize_t r = read(fd, to, n);
        if (r <= 0) {
            if (r < 0 && errno == EINTR)
                continue;
            return -1;
        }
        to = (char *) to + r;
        n -= r;
    }
    return 0;
}

static int write_all(int fd, const void *from, size_t n)
{
    while (n) {
        ssize_t r = send(fd, from, n, MSG_NOSIGNAL);
        if (r <= 0) {
            if (r < 0 && errno == EINTR)
                continue;
            return -1;
        }
        from = (const char *) from + r;
        n -= r;
    }
    return 0;
}

static const char *encoder_name;
static int encoder_rate; /* the frame rate it is told of, from NAME@RATE */

static void *client(void *arg)
{
    int fd = (int) (intptr_t) arg, shm = -1;
    struct open_req req;
    struct msghdr msg;
    struct iovec iov = { &req, sizeof(req) };
    union {
        struct cmsghdr h;
        char space[CMSG_SPACE(sizeof(int))];
    } control;
    struct cmsghdr *c;
    struct stat st;
    uint8_t *map = MAP_FAILED;
    size_t size = 0;
    struct enc *e = NULL;
    int32_t status = 1;
    int ahead = 0, waiting = 0;

    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = &control;
    msg.msg_controllen = sizeof(control);
    if (recvmsg(fd, &msg, MSG_WAITALL) != sizeof(req))
        goto end;
    for (c = CMSG_FIRSTHDR(&msg); c; c = CMSG_NXTHDR(&msg, c))
        if (c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS)
            memcpy(&shm, CMSG_DATA(c), sizeof(int));
    ahead = req.version == VERSION_AHEAD;
    if (req.magic != MAGIC || (req.version != VERSION && !ahead) || shm < 0 || req.width < 16 ||
        req.height < 16 || req.width > 8192 || req.height > 8192 || (req.width | req.height) & 1)
        goto answer;
    size = (size_t) req.width * req.height * 3 / 2;
    if (fstat(shm, &st) || (size_t) st.st_size < size)
        goto answer;
    map = mmap(NULL, size, PROT_READ, MAP_SHARED, shm, 0);
    if (map == MAP_FAILED)
        goto answer;
    {
        int fps = req.fps_den ? (int) (req.fps_num / req.fps_den) : 30;
        long bitrate;
        if (fps < 1 || fps > 120)
            fps = 30;
        /*
         * xrdp's own limit where it has one, otherwise a fifth of a bit a
         * pixel at each frame (12 Mbit/s for 1920x1080 at 30): what a
         * desktop's text needs to stay sharp.
         */
        bitrate = req.kbps ? (long) req.kbps * 1000 : (long) req.width * req.height * fps / 5;
        if (bitrate > 40000000)
            bitrate = 40000000;
        if (bitrate < 500000)
            bitrate = 500000;
        e = enc_open(encoder_name, req.width, req.height, fps, encoder_rate, (int) bitrate);
    }
    if (e)
        status = 0;
answer:
    if (write_all(fd, &status, sizeof(status)) || status)
        goto end;
    for (;;) {
        struct frame_req fr;
        struct frame_rep rep;
        int r;
        if (read_all(fd, &fr, sizeof(fr)))
            break;
        if (ahead && (fr.flags & 2)) {
            if (!waiting)
                break;
            waiting = 0;
            r = enc_get(e);
        } else if (ahead) {
            int32_t taken = 0;
            r = enc_put(e, map, map + (size_t) req.width * req.height, fr.flags & 1);
            if (!r && write_all(fd, &taken, sizeof(taken)))
                break;
            if (!r && !waiting) {
                /* the first frame: none before it */
                waiting = 1;
                continue;
            }
            if (!r)
                r = enc_get(e);
        } else {
            r = enc_frame(e, map, map + (size_t) req.width * req.height, fr.flags & 1);
        }
        if (r < 0) {
            fprintf(stderr, "trixie-h264: the encoder failed at %ux%u\n", req.width, req.height);
            break;
        }
        rep.size = e->out_size;
        rep.flags = r;
        if (write_all(fd, &rep, sizeof(rep)) || write_all(fd, e->out, e->out_size))
            break;
    }
end:
    if (e)
        enc_close(e);
    if (map != MAP_FAILED)
        munmap(map, size);
    if (shm >= 0)
        close(shm);
    close(fd);
    return NULL;
}

static int serve(const char *path, const char *name)
{
    struct sockaddr_un a;
    int s = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (s < 0 || strlen(path) >= sizeof(a.sun_path))
        return 1;
    memset(&a, 0, sizeof(a));
    a.sun_family = AF_UNIX;
    strcpy(a.sun_path, path);
    unlink(path);
    /* for every user in the container: xrdp encodes as its own user */
    umask(0);
    if (bind(s, (struct sockaddr *) &a, sizeof(a)) || listen(s, 8)) {
        perror("trixie-h264");
        return 1;
    }
    {
        /* NAME@RATE, as the test names it */
        static char own[128];
        char *at;
        snprintf(own, sizeof(own), "%s", name);
        at = strrchr(own, '@');
        if (at) {
            *at = 0;
            encoder_rate = atoi(at + 1);
        }
        encoder_name = own;
    }
    for (;;) {
        pthread_t t;
        pthread_attr_t attr;
        int c = accept(s, NULL, NULL);
        if (c < 0) {
            if (errno == EINTR || errno == ECONNABORTED)
                continue;
            return 1;
        }
        pthread_attr_init(&attr);
        pthread_attr_setdetachstate(&attr, PTHREAD_CREATE_DETACHED);
        if (pthread_create(&t, &attr, client, (void *) (intptr_t) c))
            close(c);
        pthread_attr_destroy(&attr);
    }
}

int main(int argc, char **argv)
{
    signal(SIGPIPE, SIG_IGN);
    setvbuf(stdout, NULL, _IONBF, 0);
    lookups();
    binder_pool();
    /*
     * The test ends with _exit: Android 5.1's media library crashed in its
     * own clean-up as the program ended, after the test.
     */
    if (argc == 2 && !strcmp(argv[1], "test"))
        _exit(test());
    if (argc == 4 && !strcmp(argv[1], "serve"))
        return serve(argv[2], argv[3]);
    fputs("usage: trixie-h264 test | trixie-h264 serve SOCKET NAME\n", stderr);
    return 2;
}
