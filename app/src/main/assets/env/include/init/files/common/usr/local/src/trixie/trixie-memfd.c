/*
 * libtrixie-memfd.so: the memory glycin puts a picture in, on kernels older
 * than 3.17.
 *
 * From Debian forky on, gdk-pixbuf reads pictures with glycin: a program of
 * its own reads the file and hands the picture over in a memfd, memory with
 * a file descriptor, which Linux has from 3.17 on (memfd_create()). glycin
 * has no other way. On an older kernel every picture failed ("Libc error:
 * ENOSYS"), the icons too, and as GTK 3 ends a program that cannot load even
 * its icon for a missing picture, Xfce's panel and desktop ended as they
 * started and the session with them.
 *
 * Here glycin gets a file in /dev/shm instead, which is memory too, made for
 * the caller's user alone and taken out of its folder at once, so that like
 * a memfd it has no name and goes with the last descriptor of it.
 *
 * glycin then seals the memory (fcntl(F_ADD_SEALS)), so that neither side
 * can shrink or change it under the other. No old kernel can do that. For a
 * file made here the answer is that it is done: the two sides are glycin's
 * own programs, of one user, and glycin does neither after it has sealed.
 * It is never said of any other file, and F_GET_SEALS, with which a program
 * asks whether it can trust memory it was given, gets the kernel's answer.
 *
 * Only glycin is answered, known by the names it gives its memfds: the
 * picture's ("glycin-frame") and that of the filter it passes to bubblewrap
 * ("seccomp-bpf-filter"), with which it finds out whether it can use
 * bubblewrap here. Other programs get the kernel's answer, as they have
 * ways of their own for an old kernel, which they leave when memfd_create()
 * works and would then miss the seals.
 *
 * To find that out glycin runs bubblewrap once, with a limit on its memory
 * of 80 percent of what is free (MemAvailable and SwapFree in /proc/meminfo)
 * after 200 MB. A kernel older than 3.14 does not say MemAvailable, so the
 * limit came out as little or nothing, the kernel killed bubblewrap as it
 * started, and glycin, which takes only bubblewrap's own words for a no,
 * went on to use it for every picture. So a limit it sets below 1 GB, which
 * is glycin's own where it cannot tell what is free, is made 1 GB here.
 * bubblewrap then says that this kernel has no namespaces for it, and glycin
 * reads its pictures without it, where no such limit is set.
 *
 * It is listed in the container's /etc/ld.so.preload on a kernel older
 * than 3.17 only. It links no C library (no DT_NEEDED): the functions it
 * passes calls on to, in glibc 2.34 and newer all in libc itself, it finds
 * with dlsym(). Rust calls fcntl() in a 64-bit container and
 * __fcntl_time64() in a 32-bit one.
 */

#define RTLD_NEXT ((void *)-1l)

#define ENOSYS 38
#define EEXIST 17

#define F_ADD_SEALS 1033
#define MFD_CLOEXEC 1u
#define MFD_ALLOW_SEALING 2u

#define RLIMIT_AS 9
#define GLYCIN_LIMIT (1024ull * 1024 * 1024)

#define O_RDWR 02
#define O_CREAT 0100
#define O_EXCL 0200
#define O_CLOEXEC 02000000
#define O_NOFOLLOW 0100000 /* as ARM has it, 32-bit and 64-bit */
#if !defined(__aarch64__) && !defined(__arm__)
#error "libtrixie-memfd: arm64 and armhf only"
#endif

/* What /proc/self/fd says of a file made here starts with this. */
#define PREFIX "/dev/shm/.trixie-memfd-"
#define PREFIX_LEN (sizeof(PREFIX) - 1)

typedef struct {
	unsigned long long cur, max;
} rlimit64;

typedef int memfd_fn(const char *, unsigned);
typedef int fcntl_fn(int, int, ...);
typedef int open_fn(const char *, int, ...);
typedef int unlink_fn(const char *);
typedef long readlink_fn(const char *, char *, unsigned long);
typedef int getpid_fn(void);
typedef int setrlimit_fn(int, const rlimit64 *);
typedef int *errno_fn(void);

extern void *dlsym(void *handle, const char *name);

static void *next(const char *name, void **cache)
{
	void *f = __atomic_load_n(cache, __ATOMIC_ACQUIRE);

	if (!f) {
		f = dlsym(RTLD_NEXT, name);
		__atomic_store_n(cache, f, __ATOMIC_RELEASE);
	}
	return f;
}

#define NEXT(type, name) \
	({ static void *c_; (type *)next(name, &c_); })

static int starts(const char *s, const char *with)
{
	while (*with)
		if (*s++ != *with++)
			return 0;
	return 1;
}

/* V in 8 hexadecimal digits at P; the end of them. */
static char *hex(char *p, unsigned v)
{
	int i;

	for (i = 28; i >= 0; i -= 4)
		*p++ = "0123456789abcdef"[(v >> i) & 15];
	return p;
}

static int shm_file(unsigned flags, int *err)
{
	static unsigned count;
	open_fn *open_ = NEXT(open_fn, "open64");
	unlink_fn *unlink_ = NEXT(unlink_fn, "unlink");
	getpid_fn *getpid_ = NEXT(getpid_fn, "getpid");
	int how = O_RDWR | O_CREAT | O_EXCL | O_NOFOLLOW;
	char path[PREFIX_LEN + 18];
	char *p;
	int fd, tries;

	if (!open_ || !unlink_ || !getpid_)
		return -1;
	if (flags & MFD_CLOEXEC)
		how |= O_CLOEXEC;
	/* A name left by a process that ended between the two steps is
	 * passed over: O_EXCL never opens what is there. */
	for (tries = 0; tries < 100; tries++) {
		for (p = path; p < path + PREFIX_LEN; p++)
			*p = PREFIX[p - path];
		p = hex(p, (unsigned)getpid_());
		*p++ = '-';
		p = hex(p, __atomic_add_fetch(&count, 1, __ATOMIC_RELAXED));
		*p = 0;
		fd = open_(path, how, 0600);
		if (fd >= 0) {
			unlink_(path);
			return fd;
		}
		if (*err != EEXIST)
			return -1;
	}
	return -1;
}

/* glycin has made a filter for bubblewrap in this process, or in the one it
 * is a child of: the limit is set in the child that becomes bubblewrap. */
static int bubblewrap;

__attribute__((visibility("default")))
int memfd_create(const char *name, unsigned flags)
{
	memfd_fn *real = NEXT(memfd_fn, "memfd_create");
	int *err = NEXT(errno_fn, "__errno_location")();
	int before = *err;
	int fd = -1;

	if (real) {
		fd = real(name, flags);
		if (fd != -1 || *err != ENOSYS)
			return fd;
	}
	if (name && !(flags & ~(MFD_CLOEXEC | MFD_ALLOW_SEALING))) {
		if (starts(name, "seccomp-bpf-filter")) {
			__atomic_store_n(&bubblewrap, 1, __ATOMIC_RELAXED);
			fd = shm_file(flags, err);
		} else if (starts(name, "glycin")) {
			fd = shm_file(flags, err);
		}
	}
	*err = fd == -1 ? ENOSYS : before;
	return fd;
}

/* Whether FD is a file made here, by this process or the one it is from. */
static int made_here(int fd)
{
	static const char dir[] = "/proc/self/fd/";
	readlink_fn *readlink_ = NEXT(readlink_fn, "readlink");
	char link[sizeof(dir) + 10], to[PREFIX_LEN + 1];
	char *p = link + sizeof(link);
	unsigned v = (unsigned)fd;
	int i;

	if (fd < 0 || !readlink_)
		return 0;
	/* Written from its end: the digits, then the folder. */
	*--p = 0;
	do
		*--p = (char)('0' + v % 10);
	while (v /= 10);
	for (i = sizeof(dir) - 2; i >= 0; i--)
		*--p = dir[i];
	if (readlink_(p, to, PREFIX_LEN) != (long)PREFIX_LEN)
		return 0;
	to[PREFIX_LEN] = 0;
	return starts(to, PREFIX);
}

static int seal(fcntl_fn *real, int fd, int cmd, void *arg)
{
	int *err, before, r;

	if (cmd != F_ADD_SEALS)
		return real(fd, cmd, arg);
	err = NEXT(errno_fn, "__errno_location")();
	before = *err;
	r = real(fd, cmd, arg);
	if (r != -1 || !made_here(fd))
		return r;
	*err = before;
	return 0;
}

/* fcntl()'s third argument is a number or a pointer, or not there: it is
 * passed on as it came, as glibc does, to the function of the same name. */
#define FCNTL(name)                                                         \
	__attribute__((visibility("default")))                              \
	int name(int fd, int cmd, ...)                                       \
	{                                                                    \
		__builtin_va_list ap;                                        \
		void *arg;                                                   \
		__builtin_va_start(ap, cmd);                                 \
		arg = __builtin_va_arg(ap, void *);                          \
		__builtin_va_end(ap);                                        \
		return seal(NEXT(fcntl_fn, #name), fd, cmd, arg);            \
	}

FCNTL(fcntl)
FCNTL(fcntl64)
FCNTL(__fcntl_time64)

__attribute__((visibility("default")))
int setrlimit64(int what, const rlimit64 *limit)
{
	setrlimit_fn *real = NEXT(setrlimit_fn, "setrlimit64");
	rlimit64 more = { GLYCIN_LIMIT, GLYCIN_LIMIT };

	if (what == RLIMIT_AS && limit && limit->max < GLYCIN_LIMIT &&
	    __atomic_load_n(&bubblewrap, __ATOMIC_RELAXED))
		limit = &more;
	return real(what, limit);
}
