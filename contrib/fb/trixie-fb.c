/*
 * The desktop's picture, straight from the container's X server.
 *
 * trixie-fb, in the desktop session, copies the parts of the screen that
 * change into memory this library made, and says which (its header has the
 * messages). This draws them on the session screen's surface. No picture
 * is encoded or decoded on the way, which is most of what a frame costs
 * through xrdp.
 *
 * The library listens on the abstract Unix socket "trixie-fb" between
 * start() and stop(). It takes a connection only from a system user ID
 * (below 10000, where apps' IDs begin): the container's users are such,
 * another app is not. The memory comes from trixie-fb with the picture's
 * size, a file in the container's memory that the X server writes the
 * picture to and this reads. When none comes, or it cannot be mapped here,
 * this makes Android's shared memory (ashmem), which every kernel Android
 * runs on has but an X server cannot map, and trixie-fb copies the picture
 * to it; its file descriptor goes to trixie-fb over the socket.
 *
 * The surface's buffers are upright on the panel, not on the turned screen:
 * on a device held the other way than its panel is built (a tablet with a
 * portrait panel in landscape, a phone on its side) the picture is turned
 * as it is copied, and the buffer says so. Android's compositor then has
 * nothing to turn. A compositor that cannot turn a buffer in hardware draws
 * the screen with the GPU for every frame instead, which costs more than
 * the copy, and on a Fire HD 8 (2018) with Android 10 that path leaked
 * 6 kB a frame. Android 8 brought the call that says how a buffer is
 * turned; before it the window is told through the function every
 * ANativeWindow has for such things, perform().
 *
 * DirectDisplay.java is told when trixie-fb connects (it then shows the
 * surface), when the first frame is on the surface, and again for the first
 * of each new size (it then has xrdp stop sending the picture, and shows the
 * desktop again after a turn of the device) and when trixie-fb is gone. A trixie-fb that sends
 * nothing for six seconds, not even its ping, is taken for gone.
 */
#define _GNU_SOURCE
#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/ashmem.h>
#include <poll.h>
#include <pthread.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define TAG "trixie-fb"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

#define SOCKET_NAME "trixie-fb"
#define MAGIC 0x31424654u /* "TFB1" */
#define MSG_WORDS 6
/* from trixie-fb */
#define MSG_HELLO 1u
#define MSG_FRAME 2u
#define MSG_PING 3u
/* to trixie-fb */
#define MSG_MEM 1u
#define MSG_ACK 2u
#define MSG_MAPPED 3u

#define FIRST_APP_UID 10000
#define MAX_SIDE 16384u
#define SILENCE_MS 6000

/* what DirectDisplay.onState() gets; with STATE_CONNECTED, the canvas's size */
#define STATE_GONE 0
#define STATE_CONNECTED 1
#define STATE_SHOWN 2

static JavaVM* vm;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
/* under the lock */
static ANativeWindow* window;
static const uint32_t* pixels; /* the shared memory: width x height, BGRX */
static size_t pixels_size;
static uint32_t width, height;
/*
 * The size of the surface's buffers, as the picture lies: the picture's, or
 * higher. A picture as wide as the one before and less high, as the desktop's
 * is while Android's keyboard is open, is drawn at the top of buffers of the
 * size before: the surface and its buffers then never change size for the
 * keyboard, so Android never scales the one to the other for the moment in
 * which only one of them has changed. The rows under the picture keep what
 * they showed; the keyboard is over them.
 */
static uint32_t canvas_width, canvas_height;
static int rotation;   /* quarter turns of the screen from the panel: Display.getRotation() */
static int have_frame; /* the memory holds a whole picture */
static int shown;      /* a frame reached the surface since it was set */
/* when the last frame that changed a hundredth of the picture or more was drawn, as SystemClock.uptimeMillis() counts: the session waits for
 * the picture to stop changing before it shows the desktop again after a turn */
static volatile int64_t last_frame_ms;

static pthread_t thread;
static int running;
static int listener = -1;
static int wake[2] = { -1, -1 };
static jobject callback;
static jmethodID on_state;

static int shared_memory(size_t size)
{
	/* Android 8 and newer: the library call, which later versions require. */
	void* lib = dlopen("libandroid.so", RTLD_NOW);
	int (*create)(const char*, size_t) =
	    lib ? (int (*)(const char*, size_t))dlsym(lib, "ASharedMemory_create") : NULL;
	if (create)
	{
		int fd = create(TAG, size);
		if (fd >= 0)
			return fd;
	}
	int fd = open("/dev/ashmem", O_RDWR | O_CLOEXEC);
	if (fd < 0)
		return -1;
	if (ioctl(fd, ASHMEM_SET_NAME, TAG) < 0 || ioctl(fd, ASHMEM_SET_SIZE, size) < 0)
	{
		close(fd);
		return -1;
	}
	return fd;
}

static void forget_memory(void)
{
	if (pixels)
		munmap((void*)pixels, pixels_size);
	pixels = NULL;
	pixels_size = 0;
	width = height = 0;
	have_frame = 0;
}

/*
 * The start of Android's ANativeWindow, as it has been since Android 4:
 * what Android 7 and older are asked through. perform() takes an operation
 * and its values.
 */
struct old_window
{
	int magic;
	int version;
	void* reserved[4];
	void (*inc_ref)(void*);
	void (*dec_ref)(void*);
	uint32_t flags;
	int min_swap_interval;
	int max_swap_interval;
	float xdpi;
	float ydpi;
	intptr_t oem[4];
	int (*set_swap_interval)(void*, int);
	int (*dequeue_buffer_deprecated)(void*, void*);
	int (*lock_buffer_deprecated)(void*, void*);
	int (*queue_buffer_deprecated)(void*, void*);
	int (*query)(const void*, int, int*);
	int (*perform)(void*, int, ...);
};
#define OLD_WINDOW_MAGIC 0x5f776e64 /* "_wnd" */
#define OLD_WINDOW_SET_BUFFERS_TRANSFORM 6

/* ANativeWindow_setBuffersTransform(), which Android 8 brought, or none. */
static int32_t (*set_transform(void))(ANativeWindow*, int32_t)
{
	static int looked;
	static int32_t (*call)(ANativeWindow*, int32_t);
	if (!looked)
	{
		void* lib = dlopen("libnativewindow.so", RTLD_NOW);
		if (lib)
			call = (int32_t (*)(ANativeWindow*, int32_t))dlsym(
			    lib, "ANativeWindow_setBuffersTransform");
		looked = 1;
	}
	return call;
}

/* Says how the compositor is to turn the window's buffers. True when it took it. */
static int transform(ANativeWindow* w, int32_t how)
{
	if (set_transform())
		return set_transform()(w, how) == 0;
	struct old_window* old = (struct old_window*)w;
	if (old->magic != OLD_WINDOW_MAGIC || !old->perform)
		return 0;
	return old->perform(w, OLD_WINDOW_SET_BUFFERS_TRANSFORM, (int)how) == 0;
}

/* How the buffers are turned: 0 when the screen is upright on the panel. Under the lock. */
static int turned;
static int turn(void)
{
	return turned;
}

static inline uint32_t rgbx(uint32_t p)
{
	return 0xff000000u | (p & 0x0000ff00u) | ((p >> 16) & 0xffu) | ((p & 0xffu) << 16);
}

/*
 * A quarter turn is copied in tiles: a row of the buffer is a column of the
 * picture, so a whole row would take one pixel from each of the picture's
 * rows, each from memory the processor has not at hand, and none that it
 * fetches ahead by itself (the rows are more than a page apart). A tile is
 * first gathered from the picture, as many pixels of each row as share a
 * line of the processor's cache, with the rows to come asked for ahead;
 * then it is written to the buffer along its rows.
 */
#define TILE_ROWS 16    /* of the buffer: pixels of one row of the picture */
#define TILE_COLUMNS 64 /* of the buffer: rows of the picture */
#define TILE_AHEAD 8

/*
 * The rectangles of the last two frames, in the buffer. A lock of part of a
 * buffer has Android first copy into it, from the one shown, what changed
 * since it was last drawn: where buffers are not cached (the RK3288's)
 * reading them is slow, 50 ms after a whole new screen. The memory has all
 * of the picture, so those rectangles are asked for as well and drawn from
 * it, which only writes to the buffer. Under the lock.
 */
#define RECENT 2
static ARect recent[RECENT];

static void add_rect(ARect* to, const ARect* r)
{
	if (r->right <= r->left || r->bottom <= r->top)
		return;
	if (r->left < to->left)
		to->left = r->left;
	if (r->top < to->top)
		to->top = r->top;
	if (r->right > to->right)
		to->right = r->right;
	if (r->bottom > to->bottom)
		to->bottom = r->bottom;
}

/*
 * Draws the rectangle, or more when the surface asks for more (its buffer
 * may be two frames old). X's pixels are blue, green, red, unused in
 * memory; the surface's are red, green, blue, unused. Under the lock.
 *
 * With the screen a quarter turn from the panel the buffer is the picture
 * turned back by it: its width is the picture's height.
 */
static int draw(int32_t x, int32_t y, int32_t w, int32_t h)
{
	ANativeWindow_Buffer buffer;
	const int32_t W = (int32_t)width, H = (int32_t)height;
	const int t = turn();
	ARect dirty;

	if (!window || !pixels || !have_frame)
		return 0;
	/* where the turned picture lies in the buffer: the rows the canvas has
	 * under the picture are columns left of it after one quarter turn, and
	 * rows above it after two */
	const int32_t under = canvas_height > height ? (int32_t)(canvas_height - height) : 0;
	const int32_t ox = t == 1 ? under : 0, oy = t == 2 ? under : 0;
	/* the rectangle in the buffer */
	switch (t)
	{
	case 1:
		dirty = (ARect){ H - y - h, x, H - y, x + w };
		break;
	case 2:
		dirty = (ARect){ W - x - w, H - y - h, W - x, H - y };
		break;
	case 3:
		dirty = (ARect){ y, W - x - w, y + h, W - x };
		break;
	default:
		dirty = (ARect){ x, y, x + w, y + h };
		break;
	}
	dirty.left += ox;
	dirty.right += ox;
	dirty.top += oy;
	dirty.bottom += oy;
	const ARect mine = dirty;
	for (int i = 0; i < RECENT; i++)
		add_rect(&dirty, &recent[i]);
	if (ANativeWindow_lock(window, &buffer, &dirty) != 0)
		return 0;
	memmove(recent + 1, recent, sizeof(recent) - sizeof(recent[0]));
	recent[0] = mine;

	uint32_t* bits = buffer.bits;
	const size_t stride = (size_t)buffer.stride;
	const int32_t bw = (t & 1) ? H : W, bh = (t & 1) ? W : H;
	/*
	 * Android may ask for more than the rectangle, as for a buffer that has
	 * no picture yet: what it asks for outside the picture is black.
	 */
	{
		const int32_t l = dirty.left < 0 ? 0 : dirty.left;
		const int32_t r = dirty.right > buffer.width ? buffer.width : dirty.right;
		const int32_t b = dirty.bottom > buffer.height ? buffer.height : dirty.bottom;
		for (int32_t row = dirty.top < 0 ? 0 : dirty.top; row < b && l < r; row++)
		{
			uint32_t* line = bits + (size_t)row * stride;
			if (row < oy || row >= oy + bh)
			{
				memset(line + l, 0, (size_t)(r - l) * 4);
				continue;
			}
			if (l < ox)
				memset(line + l, 0, (size_t)((r < ox ? r : ox) - l) * 4);
			if (r > ox + bw)
				memset(line + (l > ox + bw ? l : ox + bw), 0,
				       (size_t)(r - (l > ox + bw ? l : ox + bw)) * 4);
		}
	}
	/* the rectangle in the turned picture; BITS is where that begins */
	int32_t left = dirty.left - ox < 0 ? 0 : dirty.left - ox;
	int32_t top = dirty.top - oy < 0 ? 0 : dirty.top - oy;
	int32_t right = dirty.right - ox, bottom = dirty.bottom - oy;
	if (right > bw)
		right = bw;
	if (right > buffer.width - ox)
		right = buffer.width - ox;
	if (bottom > bh)
		bottom = bh;
	if (bottom > buffer.height - oy)
		bottom = buffer.height - oy;
	bits += (size_t)oy * stride + (size_t)ox;
	if (t == 0)
	{
		/* a row is made here and written to the buffer in one go, which is
		 * more than twice as fast where the buffer is not cached */
		static uint32_t line[MAX_SIDE];
		for (int32_t row = top; row < bottom; row++)
		{
			const uint32_t* src = pixels + (size_t)row * width + left;
			uint32_t* dst = bits + (size_t)row * stride + left;
			for (int32_t i = 0; i < right - left; i++)
				line[i] = rgbx(src[i]);
			memcpy(dst, line, (size_t)(right - left) * 4);
		}
	}
	else if (t == 2)
	{
		for (int32_t row = top; row < bottom; row++)
		{
			const uint32_t* src = pixels + (size_t)(H - 1 - row) * width + (W - right);
			uint32_t* dst = bits + (size_t)row * stride + left;
			const int32_t n = right - left;
			for (int32_t i = 0; i < n; i++)
				dst[i] = rgbx(src[n - 1 - i]);
		}
	}
	else
	{
		/*
		 * A quarter turn. Buffer (column, row) is picture (row, H - 1 -
		 * column) for one turn and (W - 1 - row, column) for three: along
		 * a row of the buffer the picture is walked up or down a column.
		 */
		const ptrdiff_t step = t == 1 ? -(ptrdiff_t)width : (ptrdiff_t)width;
		uint32_t tile[TILE_COLUMNS][TILE_ROWS];
		for (int32_t row0 = top; row0 < bottom; row0 += TILE_ROWS)
		{
			const int32_t rows = bottom - row0 < TILE_ROWS ? bottom - row0 : TILE_ROWS;
			for (int32_t column0 = left; column0 < right; column0 += TILE_COLUMNS)
			{
				const int32_t n =
				    right - column0 < TILE_COLUMNS ? right - column0 : TILE_COLUMNS;
				/* the picture's pixel for (column0, row0), and on along its row */
				const uint32_t* src =
				    t == 1 ? pixels + (size_t)(H - 1 - column0) * width + row0
				           : pixels + (size_t)column0 * width + (W - 1 - row0);
				for (int32_t i = 0; i < n; i++, src += step)
				{
					__builtin_prefetch((const void*)((uintptr_t)src +
					                                 (uintptr_t)(TILE_AHEAD * step * 4)));
					if (t == 1)
						for (int32_t r = 0; r < rows; r++)
							tile[i][r] = rgbx(src[r]);
					else
						for (int32_t r = 0; r < rows; r++)
							tile[i][r] = rgbx(*(src - r));
				}
				for (int32_t r = 0; r < rows; r++)
				{
					uint32_t* dst = bits + (size_t)(row0 + r) * stride + column0;
					for (int32_t i = 0; i < n; i++)
						dst[i] = tile[i][r];
				}
			}
		}
	}
	return ANativeWindow_unlockAndPost(window) == 0;
}

/* What ANativeWindow_setBuffersTransform() takes: how the compositor turns a buffer. */
#define TRANSFORM_ROTATE_90 4
#define TRANSFORM_ROTATE_180 3
#define TRANSFORM_ROTATE_270 7

static void set_geometry(void)
{
	static const int32_t back[4] = { 0, TRANSFORM_ROTATE_270, TRANSFORM_ROTATE_180,
		                         TRANSFORM_ROTATE_90 };
	int t = rotation;

	memset(recent, 0, sizeof(recent));
	if (!window)
		return;
	/* a window that cannot be told gets its buffers upright on the screen */
	if (!transform(window, back[t]))
		t = 0;
	turned = t;
	if (canvas_width && canvas_height)
		ANativeWindow_setBuffersGeometry(window,
		                                 (int32_t)((t & 1) ? canvas_height : canvas_width),
		                                 (int32_t)((t & 1) ? canvas_width : canvas_height),
		                                 WINDOW_FORMAT_RGBX_8888);
}

static void tell(JNIEnv* env, int state, uint32_t w, uint32_t h)
{
	(*env)->CallVoidMethod(env, callback, on_state, (jint)state, (jint)w, (jint)h);
	if ((*env)->ExceptionCheck(env))
		(*env)->ExceptionClear(env);
}

static int read_all(int fd, void* data, size_t size)
{
	char* at = data;
	while (size > 0)
	{
		ssize_t n = recv(fd, at, size, 0);
		if (n == 0 || (n < 0 && errno != EINTR))
			return 0;
		if (n > 0)
		{
			at += n;
			size -= (size_t)n;
		}
	}
	return 1;
}

/* A message, and the file descriptor that came with it, or -1. */
static int read_message(int fd, uint32_t* words, int* passed)
{
	struct iovec iov = { words, MSG_WORDS * sizeof(uint32_t) };
	union {
		char space[CMSG_SPACE(sizeof(int))];
		struct cmsghdr align;
	} control;
	struct msghdr msg = { 0 };
	ssize_t n;

	*passed = -1;
	msg.msg_iov = &iov;
	msg.msg_iovlen = 1;
	msg.msg_control = control.space;
	msg.msg_controllen = sizeof(control.space);
	do
		n = recvmsg(fd, &msg, MSG_CMSG_CLOEXEC);
	while (n < 0 && errno == EINTR);
	if (n <= 0)
		return 0;
	for (struct cmsghdr* c = CMSG_FIRSTHDR(&msg); c; c = CMSG_NXTHDR(&msg, c))
		if (c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS &&
		    c->cmsg_len == CMSG_LEN(sizeof(int)))
			memcpy(passed, CMSG_DATA(c), sizeof(int));
	if ((size_t)n < iov.iov_len &&
	    !read_all(fd, (char*)words + n, iov.iov_len - (size_t)n))
	{
		if (*passed >= 0)
			close(*passed);
		*passed = -1;
		return 0;
	}
	return 1;
}

static int send_message(int fd, uint32_t type, uint32_t value, int pass_fd)
{
	uint32_t words[MSG_WORDS] = { MAGIC, type, value, 0, 0, 0 };
	struct iovec iov = { words, sizeof(words) };
	union {
		char space[CMSG_SPACE(sizeof(int))];
		struct cmsghdr align;
	} control;
	struct msghdr msg = { 0 };

	msg.msg_iov = &iov;
	msg.msg_iovlen = 1;
	if (pass_fd >= 0)
	{
		memset(&control, 0, sizeof(control));
		msg.msg_control = control.space;
		msg.msg_controllen = sizeof(control.space);
		struct cmsghdr* c = CMSG_FIRSTHDR(&msg);
		c->cmsg_level = SOL_SOCKET;
		c->cmsg_type = SCM_RIGHTS;
		c->cmsg_len = CMSG_LEN(sizeof(int));
		memcpy(CMSG_DATA(c), &pass_fd, sizeof(int));
	}
	return sendmsg(fd, &msg, MSG_NOSIGNAL) == (ssize_t)sizeof(words);
}

/*
 * HELLO: a picture of that size, in the memory that came with it (offered,
 * or -1) or in new memory that goes to trixie-fb.
 */
static int hello(int fd, uint32_t w, uint32_t h, int offered, uint32_t* canvas)
{
	if (w == 0 || h == 0 || w > MAX_SIDE || h > MAX_SIDE)
		return 0;
	size_t size = (size_t)w * h * 4;
	void* map = MAP_FAILED;
	struct stat st;
	int ok;

	if (offered >= 0 && fstat(offered, &st) == 0 && S_ISREG(st.st_mode) &&
	    (uint64_t)st.st_size >= size)
		map = mmap(NULL, size, PROT_READ, MAP_SHARED, offered, 0);
	const int theirs = map != MAP_FAILED;
	if (theirs)
		ok = send_message(fd, MSG_MAPPED, 0, -1);
	else
	{
		int memory = shared_memory(size);
		if (memory < 0)
			return 0;
		map = mmap(NULL, size, PROT_READ, MAP_SHARED, memory, 0);
		ok = map != MAP_FAILED && send_message(fd, MSG_MEM, (uint32_t)size, memory);
		close(memory);
	}
	LOGI("%ux%u picture in %s memory", w, h, theirs ? "the X server's" : "this app's");
	if (!ok)
	{
		if (map != MAP_FAILED)
			munmap(map, size);
		return 0;
	}
	pthread_mutex_lock(&lock);
	forget_memory();
	pixels = map;
	pixels_size = size;
	width = w;
	height = h;
	if (w != canvas_width || h > canvas_height)
	{
		canvas_width = w;
		canvas_height = h;
		set_geometry();
	}
	canvas[0] = canvas_width;
	canvas[1] = canvas_height;
	pthread_mutex_unlock(&lock);
	return 1;
}

static void serve(JNIEnv* env, int fd)
{
	int told_shown = 0;

	for (;;)
	{
		struct pollfd fds[2] = { { fd, POLLIN, 0 }, { wake[0], POLLIN, 0 } };
		int n = poll(fds, 2, SILENCE_MS);
		if (n < 0 && errno == EINTR)
			continue;
		if (n <= 0 || fds[1].revents || !(fds[0].revents & POLLIN))
			break;

		uint32_t m[MSG_WORDS];
		int passed;
		if (!read_message(fd, m, &passed))
			break;
		if (m[0] != MAGIC)
		{
			if (passed >= 0)
				close(passed);
			break;
		}
		if (m[1] == MSG_HELLO)
		{
			uint32_t canvas[2] = { 0, 0 };
			int ok = hello(fd, m[2], m[3], passed, canvas);
			if (passed >= 0)
				close(passed);
			passed = -1;
			if (!ok)
				break;
			/* the first frame of a picture of another size is told again */
			told_shown = 0;
			tell(env, STATE_CONNECTED, canvas[0], canvas[1]);
		}
		if (passed >= 0)
			close(passed);
		if (m[1] == MSG_FRAME)
		{
			int drawn = 0, first = 0, large = 0;
			pthread_mutex_lock(&lock);
			if (pixels && m[2] < width && m[3] < height && m[4] <= width - m[2] &&
			    m[5] <= height - m[3])
			{
				if (!have_frame)
				{
					/* the first one is the whole picture */
					have_frame = 1;
					large = 1;
					drawn = draw(0, 0, (int32_t)width, (int32_t)height);
				}
				else
				{
					/* a small change, as a clock's or a text cursor's, is not the desktop
					 * settling after a turn */
					large = (uint64_t)m[4] * m[5] * 100 >= (uint64_t)width * height;
					drawn = draw((int32_t)m[2], (int32_t)m[3], (int32_t)m[4], (int32_t)m[5]);
				}
				if (drawn && !shown)
					shown = first = 1;
			}
			pthread_mutex_unlock(&lock);
			if (drawn && large)
			{
				struct timespec now;
				clock_gettime(CLOCK_MONOTONIC, &now);
				last_frame_ms = (int64_t)now.tv_sec * 1000 + now.tv_nsec / 1000000;
			}
			if (!send_message(fd, MSG_ACK, 0, -1))
				break;
			if (first || (drawn && !told_shown))
			{
				told_shown = 1;
				tell(env, STATE_SHOWN, 0, 0);
			}
		}
	}

	pthread_mutex_lock(&lock);
	forget_memory();
	pthread_mutex_unlock(&lock);
	tell(env, STATE_GONE, 0, 0);
}

static void* run(void* unused)
{
	JNIEnv* env;
	(void)unused;
	if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK)
		return NULL;

	for (;;)
	{
		struct pollfd fds[2] = { { listener, POLLIN, 0 }, { wake[0], POLLIN, 0 } };
		int n = poll(fds, 2, -1);
		if (n < 0 && errno == EINTR)
			continue;
		if (n <= 0 || fds[1].revents)
			break;
		int fd = accept4(listener, NULL, NULL, SOCK_CLOEXEC);
		if (fd < 0)
			continue;
		struct ucred peer;
		socklen_t length = sizeof(peer);
		if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &peer, &length) == 0 &&
		    peer.uid < FIRST_APP_UID)
		{
			LOGI("trixie-fb connected (pid %d, uid %d)", (int)peer.pid, (int)peer.uid);
			serve(env, fd);
			LOGI("trixie-fb gone");
		}
		close(fd);
	}

	(*vm)->DetachCurrentThread(vm);
	return NULL;
}

static void close_all(void)
{
	if (listener >= 0)
		close(listener);
	if (wake[0] >= 0)
		close(wake[0]);
	if (wake[1] >= 0)
		close(wake[1]);
	listener = wake[0] = wake[1] = -1;
}

JNIEXPORT jboolean JNICALL
Java_com_freerdp_freerdpcore_presentation_DirectDisplay_nativeStart(JNIEnv* env, jobject self)
{
	struct sockaddr_un address = { 0 };

	if (running)
		return JNI_TRUE;
	/* the window may be another than at the last start: the canvas is the next picture's */
	pthread_mutex_lock(&lock);
	canvas_width = canvas_height = 0;
	pthread_mutex_unlock(&lock);
	(*env)->GetJavaVM(env, &vm);
	jclass cls = (*env)->GetObjectClass(env, self);
	on_state = (*env)->GetMethodID(env, cls, "onState", "(III)V");
	if (!on_state)
		return JNI_FALSE;

	/* An abstract name: the container has its own files, not its own names. */
	address.sun_family = AF_UNIX;
	memcpy(address.sun_path + 1, SOCKET_NAME, sizeof(SOCKET_NAME) - 1);
	socklen_t length = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + sizeof(SOCKET_NAME));
	listener = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
	if (listener < 0 || bind(listener, (struct sockaddr*)&address, length) < 0 ||
	    listen(listener, 1) < 0 || pipe2(wake, O_CLOEXEC) < 0)
	{
		LOGI("cannot listen: %s", strerror(errno));
		close_all();
		return JNI_FALSE;
	}
	callback = (*env)->NewGlobalRef(env, self);
	if (pthread_create(&thread, NULL, run, NULL) != 0)
	{
		(*env)->DeleteGlobalRef(env, callback);
		callback = NULL;
		close_all();
		return JNI_FALSE;
	}
	running = 1;
	return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_freerdp_freerdpcore_presentation_DirectDisplay_nativeStop(JNIEnv* env, jobject self)
{
	(void)self;
	if (!running)
		return;
	if (write(wake[1], "", 1) < 0)
		LOGI("cannot wake the thread: %s", strerror(errno));
	pthread_join(thread, NULL);
	close_all();
	(*env)->DeleteGlobalRef(env, callback);
	callback = NULL;
	running = 0;
}

/* When the last frame was drawn (SystemClock.uptimeMillis()), 0 before the first. */
JNIEXPORT jlong JNICALL
Java_com_freerdp_freerdpcore_presentation_DirectDisplay_nativeLastFrame(JNIEnv* env, jobject self)
{
	(void)env;
	(void)self;
	return (jlong)last_frame_ms;
}

/* The surface to draw on, or none. True when the picture is on it. */
JNIEXPORT jboolean JNICALL
Java_com_freerdp_freerdpcore_presentation_DirectDisplay_nativeSetSurface(JNIEnv* env, jobject self,
                                                                         jobject surface)
{
	int drawn = 0;
	(void)self;
	pthread_mutex_lock(&lock);
	if (window)
		ANativeWindow_release(window);
	window = surface ? ANativeWindow_fromSurface(env, surface) : NULL;
	shown = 0;
	if (window)
	{
		set_geometry();
		drawn = draw(0, 0, (int32_t)width, (int32_t)height);
		shown = drawn;
	}
	pthread_mutex_unlock(&lock);
	return drawn ? JNI_TRUE : JNI_FALSE;
}

/* The screen's quarter turns from the panel. True when the picture is on the surface. */
JNIEXPORT jboolean JNICALL
Java_com_freerdp_freerdpcore_presentation_DirectDisplay_nativeSetRotation(JNIEnv* env, jobject self,
                                                                          jint turns)
{
	int drawn = 1;
	(void)env;
	(void)self;
	pthread_mutex_lock(&lock);
	if (rotation != (turns & 3))
	{
		rotation = turns & 3;
		set_geometry();
		drawn = draw(0, 0, (int32_t)width, (int32_t)height);
	}
	pthread_mutex_unlock(&lock);
	return drawn ? JNI_TRUE : JNI_FALSE;
}
