/*
 * libtrixie-pidfd.so: pidfds for systemd on kernels older than 5.3.
 *
 * A pidfd is a file descriptor for a process: it becomes readable when the
 * process ends, and a signal sent through it cannot reach another process
 * that took the same number. Linux has pidfd_open() from 5.3 on. Debian
 * forky's systemd (258 and newer) requires it: pam_systemd stops with
 * "Failed to acquire PID reference on ourselves: Function not implemented"
 * and logind, which watches a session's first process through a pidfd,
 * makes no session. Android phones and tablets run older kernels (3.10 to
 * 5.4 on the devices Trixie is tried on).
 *
 * On a kernel without pidfd_open(), this gives systemd's code one: a pipe,
 * whose read end stands for the process.
 *
 *   - pidfd_open(PID, FLAGS), and the same through syscall(), checks that
 *     PID runs and returns the read end of a new pipe. glibc 2.36 and newer
 *     have pidfd_open(), and systemd calls it when it is there (dlsym);
 *     without it, syscall(). A thread of this library looks at the
 *     process four times a second (/proc/PID/stat) and, once it has ended
 *     (gone, a zombie, or a new process with the same number, told by its
 *     start time), writes a byte to the pipe, which makes the read end
 *     readable as a pidfd would be. The thread ends, and closes the write
 *     end, when every copy of the read end is closed.
 *   - pidfd_send_signal(FD, ...), and the same through syscall(), sends the
 *     signal to the process, or fails with ESRCH once it has ended.
 *   - waitid(P_PIDFD, FD, ...) waits for the process as waitid(P_PID).
 *   - fopen() and openat() of /proc/self/fdinfo/FD give the "Pid:" line
 *     systemd reads to tell a pidfd's process ("-1" once it has ended).
 *     systemd 258 and newer takes the first; trixie's, 257, the second,
 *     and only from a regular file: without it logind refuses a session
 *     with "Inappropriate ioctl for device".
 *
 * systemd 258 and newer also know a process's control group only from the
 * line of the unified cgroup v2 hierarchy in /proc/PID/cgroup ("0::PATH"),
 * which a kernel older than 4.5 does not have: journald exits ("Failed to
 * acquire cgroup root path") and logind cannot tell which session a
 * process is in. There the container mounts the older hierarchy named
 * "systemd" (/sys/fs/cgroup/systemd), where android-systemd-dbus makes the
 * sessions' scopes. So fopen() of /proc/PID/cgroup, from systemd's code,
 * gives the file with a line "0::PATH" added, PATH being the process's
 * group in that hierarchy, when the file has no "0:" line of its own.
 *
 * The pipes are told apart by their inode, the number in "pipe:[N]" that
 * /proc/self/fd/FD links to, so a copy of one (dup()) is known too. A pipe
 * that root's process makes is also noted in /run/trixie-pidfd, so that
 * the process it is passed to knows it: pam_systemd hands logind its own
 * over D-Bus when logind's Varlink interface is not there.
 *
 * Only calls from systemd's own code are answered: a caller whose file
 * (dladdr) has "systemd" in its name (libsystemd-shared, libsystemd.so.0,
 * pam_systemd.so, the programs in /usr/lib/systemd). Every other program,
 * GLib for one, still gets ENOSYS and its own fallback. A kernel with
 * pidfd_open() answers every call itself: the first call tries it, and
 * when it is there this library only passes calls on, but for one.
 *
 * Android's kernels from 4.9 to 4.19 have pidfd_open() (Android's own
 * backport) without waitid(P_PIDFD), which Linux has from 5.4 on. GLib
 * watches every child through a pidfd when pidfd_open() works, and its
 * waitid(P_PIDFD) then fails with EINVAL: no child's status is taken and
 * each stays a zombie. So for any caller, a waitid(P_PIDFD) the kernel
 * refuses with EINVAL waits for the pidfd's process by its number (the
 * "Pid:" line of /proc/self/fdinfo/FD) instead.
 *
 * It is listed in the container's /etc/ld.so.preload on such a kernel. It
 * links no C library (no DT_NEEDED): what it takes from the program's C
 * library, glibc 2.34 or newer, it finds with dlsym(). Its own system
 * calls are those Linux 3.10 has.
 */

#include <stdarg.h>

typedef unsigned long long u64;

#define AT_FDCWD (-100)
#define O_RDONLY 0
#define O_NONBLOCK 04000
#define O_CLOEXEC 02000000
#define O_WRONLY 1
#define O_RDWR 2
#define O_CREAT 0100
#define O_EXCL 0200
#define O_TRUNC 01000
#define O_NOFOLLOW 0100000
#define O_DIRECTORY 040000
#define EINVAL 22
#define ESRCH 3
#define ENOSYS 38
#define EMFILE 24
#define EBADF 9
#define POLLERR 0x008
#define POLLHUP 0x010
#define POLLNVAL 0x020
#define P_PID 1
#define P_PIDFD 3
#define RTLD_DEFAULT ((void *)0)
#define RTLD_NEXT ((void *)-1l)

#define NR_PIDFD_SEND_SIGNAL 424
#define NR_PIDFD_OPEN 434

#if defined(__aarch64__)
#define NR_OPENAT 56
#define NR_PWRITE64 68
#define NR_CLOSE 57
#define NR_PIPE2 59
#define NR_READ 63
#define NR_WRITE 64
#define NR_READLINKAT 78
#define NR_PPOLL 73
#define NR_KILL 129
#define NR_RT_SIGQUEUEINFO 138
#define NR_GETPID 172
#define NR_FCNTL 25
#define NR_MKDIRAT 34
#define NR_UNLINKAT 35
#define NR_FSTATAT 79
#define NR_GETEUID 175
#define NR_GETDENTS64 61

static long sys6(long n, long a, long b, long c, long d, long e, long f)
{
	register long x8 __asm__("x8") = n;
	register long x0 __asm__("x0") = a;
	register long x1 __asm__("x1") = b;
	register long x2 __asm__("x2") = c;
	register long x3 __asm__("x3") = d;
	register long x4 __asm__("x4") = e;
	register long x5 __asm__("x5") = f;
	__asm__ volatile("svc 0"
			 : "+r"(x0)
			 : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5)
			 : "memory");
	return x0;
}
#elif defined(__arm__)
#define NR_READ 3
#define NR_WRITE 4
#define NR_CLOSE 6
#define NR_GETPID 20
#define NR_KILL 37
#define NR_RT_SIGQUEUEINFO 178
#define NR_OPENAT 322
#define NR_PWRITE64 181
#define NR_READLINKAT 332
#define NR_PPOLL 336
#define NR_PIPE2 359
#define NR_FCNTL 55
#define NR_GETEUID 201
#define NR_GETDENTS64 217
#define NR_MKDIRAT 323
#define NR_FSTATAT 327
#define NR_UNLINKAT 328

static long sys6(long n, long a, long b, long c, long d, long e, long f)
{
	register long r7 __asm__("r7") = n;
	register long r0 __asm__("r0") = a;
	register long r1 __asm__("r1") = b;
	register long r2 __asm__("r2") = c;
	register long r3 __asm__("r3") = d;
	register long r4 __asm__("r4") = e;
	register long r5 __asm__("r5") = f;
	__asm__ volatile("svc 0"
			 : "+r"(r0)
			 : "r"(r7), "r"(r1), "r"(r2), "r"(r3), "r"(r4), "r"(r5)
			 : "memory");
	return r0;
}
#else
#error "32-bit or 64-bit ARM only"
#endif

#define sys(n, a, b, c) sys6((n), (long)(a), (long)(b), (long)(c), 0, 0, 0)

extern void *dlsym(void *handle, const char *name);

typedef struct {
	const char *dli_fname;
	void *dli_fbase;
	const char *dli_sname;
	void *dli_saddr;
} dl_info;

typedef long syscall_fn(long, long, long, long, long, long, long);
typedef int waitid_fn(int, unsigned int, void *, int);
typedef void *fopen_fn(const char *, const char *);
typedef int openat_fn(int, const char *, int, ...);
typedef void *fdopen_fn(int, const char *);
typedef int dladdr_fn(const void *, dl_info *);
typedef int pthread_create_fn(unsigned long *, const void *, void *(*)(void *), void *);
typedef int pthread_detach_fn(unsigned long);
typedef int *errno_fn(void);

static void *lookup(void *handle, const char *name, void **cache)
{
	void *f = __atomic_load_n(cache, __ATOMIC_ACQUIRE);

	if (!f) {
		f = dlsym(handle, name);
		__atomic_store_n(cache, f, __ATOMIC_RELEASE);
	}
	return f;
}

#define NEXT(type, name) \
	({ static void *c_; (type *)lookup(RTLD_NEXT, name, &c_); })
#define LIBC(type, name) \
	({ static void *c_; (type *)lookup(RTLD_DEFAULT, name, &c_); })

static long fail(int e)
{
	errno_fn *loc = LIBC(errno_fn, "__errno_location");

	if (loc)
		*loc() = e;
	return -1;
}

/* Whether the kernel has pidfd_open(): -1 not known yet, 0 no, 1 yes. */
static int kernel_pidfd = -1;

static int from_systemd(const void *caller)
{
	dladdr_fn *da = LIBC(dladdr_fn, "dladdr");
	dl_info info = { 0, 0, 0, 0 };
	const char *p;

	if (!da || !da(caller, &info) || !info.dli_fname)
		return 0;
	for (p = info.dli_fname; *p; p++)
		if (p[0] == 's' && p[1] == 'y' && p[2] == 's' && p[3] == 't' &&
		    p[4] == 'e' && p[5] == 'm' && p[6] == 'd')
			return 1;
	return 0;
}

static char *put_number(char *p, long v)
{
	char d[24];
	int n = 0;

	if (v < 0) {
		*p++ = '-';
		v = -v;
	}
	do {
		d[n++] = (char)('0' + v % 10);
		v /= 10;
	} while (v > 0);
	while (n > 0)
		*p++ = d[--n];
	*p = 0;
	return p;
}

static char *put_string(char *p, const char *s)
{
	while (*s)
		*p++ = *s++;
	*p = 0;
	return p;
}

/* The pipe inode FD stands for ("pipe:[N]"), or 0. */
static u64 pipe_inode(int fd)
{
	char path[40], link[64];
	const char *p;
	u64 v = 0;
	long n;

	if (fd < 0)
		return 0;
	put_number(put_string(path, "/proc/self/fd/"), fd);
	n = sys6(NR_READLINKAT, AT_FDCWD, (long)path, (long)link, sizeof(link) - 1, 0, 0);
	if (n <= 6)
		return 0;
	link[n] = 0;
	if (link[0] != 'p' || link[1] != 'i' || link[2] != 'p' || link[3] != 'e' ||
	    link[4] != ':' || link[5] != '[')
		return 0;
	for (p = link + 6; *p >= '0' && *p <= '9'; p++)
		v = v * 10 + (u64)(*p - '0');
	return *p == ']' ? v : 0;
}

/* The process's start time (field 22 of /proc/PID/stat), or 0 when it is
 * gone or a zombie. */
static u64 start_time(int pid)
{
	char path[40], buf[1024];
	const char *p, *close_paren = 0;
	int f, field;
	long n = 0, r;
	u64 v = 0;

	put_string(put_number(put_string(path, "/proc/"), pid), "/stat");
	f = (int)sys(NR_OPENAT, AT_FDCWD, path, O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return 0;
	while (n < (long)sizeof(buf) - 1 &&
	       (r = sys(NR_READ, f, buf + n, sizeof(buf) - 1 - n)) > 0)
		n += r;
	sys(NR_CLOSE, f, 0, 0);
	if (n <= 0)
		return 0;
	buf[n] = 0;
	for (p = buf; *p; p++)
		if (*p == ')')
			close_paren = p;
	if (!close_paren || close_paren[1] != ' ')
		return 0;
	p = close_paren + 2;
	if (*p == 'Z' || *p == 'X' || *p == 'x')
		return 0;
	/* p is at field 3 (the state); the start time is field 22. */
	for (field = 3; field < 22 && *p; p++)
		if (*p == ' ')
			field++;
	while (*p >= '0' && *p <= '9')
		v = v * 10 + (u64)(*p++ - '0');
	return v ? v : 1;
}

#define SLOTS 256

struct slot {
	int state;	/* 0 free, 1 being filled, 2 in use */
	int dead;	/* the process has ended */
	int pid;
	int wfd;	/* the write end, the thread's */
	int noted;	/* in REGISTRY */
	u64 inode;
	u64 start;
};

static struct slot slots[SLOTS];

/*
 * A pipe made by a process running as root is noted in REGISTRY/INODE as
 * "PID START MAKER MAKER-START", so that another process it is passed to
 * (logind, given one by pam_systemd over D-Bus) knows it too. The note
 * goes when the last copy of the read end is closed, or, when the process
 * that made it has ended first, as the next note is made. Only notes in a
 * folder and files of root's, which no one else can write, are believed.
 */
#define REGISTRY "/run/trixie-pidfd"

static void note_path(char *buf, u64 ino)
{
	char *e = put_string(buf, REGISTRY "/");
	char d[24];
	int n = 0;

	do {
		d[n++] = (char)('0' + ino % 10);
		ino /= 10;
	} while (ino > 0);
	while (n > 0)
		*e++ = d[--n];
	*e = 0;
}

static char *put_u64(char *e, u64 v)
{
	char d[24];
	int n = 0;

	do {
		d[n++] = (char)('0' + v % 10);
		v /= 10;
	} while (v > 0);
	while (n > 0)
		*e++ = d[--n];
	*e = 0;
	return e;
}

static const char *get_u64(const char *p, u64 *v)
{
	*v = 0;
	while (*p >= '0' && *p <= '9')
		*v = *v * 10 + (u64)(*p++ - '0');
	return p;
}

/* The four numbers of a note, or 0 when it cannot be read. */
static int read_numbers(const char *path, u64 v[4])
{
	char buf[96];
	const char *p;
	long n;
	int f, i;

	f = (int)sys(NR_OPENAT, AT_FDCWD, path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
	if (f < 0)
		return 0;
	n = sys(NR_READ, f, buf, sizeof(buf) - 1);
	sys(NR_CLOSE, f, 0, 0);
	if (n <= 0)
		return 0;
	buf[n] = 0;
	p = buf;
	for (i = 0; i < 4; i++) {
		p = get_u64(p, &v[i]);
		if (*p++ != (i < 3 ? ' ' : '\n'))
			return 0;
	}
	return 1;
}

/* Removes the notes whose maker has ended: nothing will take them away. */
static void clear_old_notes(void)
{
	char names[2048], path[64];
	long n, i;
	int dir;

	dir = (int)sys(NR_OPENAT, AT_FDCWD, REGISTRY, O_RDONLY | O_DIRECTORY | O_CLOEXEC);
	if (dir < 0)
		return;
	while ((n = sys(NR_GETDENTS64, dir, names, sizeof(names))) > 0) {
		for (i = 0; i < n; ) {
			/* struct linux_dirent64: ino 8, off 8, reclen 2, type 1, name */
			unsigned short reclen = *(unsigned short *)(names + i + 16);
			const char *name = names + i + 19;
			u64 v[4];

			if (name[0] >= '0' && name[0] <= '9') {
				put_string(put_string(path, REGISTRY "/"), name);
				if (read_numbers(path, v) && start_time((int)v[2]) != v[3])
					sys(NR_UNLINKAT, AT_FDCWD, path, 0);
			}
			i += reclen;
		}
	}
	sys(NR_CLOSE, dir, 0, 0);
}

static void note(struct slot *s)
{
	char path[64], text[96], *e;
	int f, me;

	if (sys(NR_GETEUID, 0, 0, 0) != 0)
		return;
	sys(NR_MKDIRAT, AT_FDCWD, REGISTRY, 0755);
	clear_old_notes();
	note_path(path, s->inode);
	f = (int)sys6(NR_OPENAT, AT_FDCWD, (long)path,
		      O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0644, 0, 0);
	if (f < 0)
		return;
	me = (int)sys(NR_GETPID, 0, 0, 0);
	e = put_number(text, s->pid);
	e = put_string(e, " ");
	e = put_u64(e, s->start);
	e = put_string(e, " ");
	e = put_number(e, me);
	e = put_string(e, " ");
	e = put_u64(e, start_time(me));
	e = put_string(e, "\n");
	if (sys(NR_WRITE, f, text, e - text) == e - text)
		s->noted = 1;
	sys(NR_CLOSE, f, 0, 0);
}

/* The owner and mode of PATH, as fstatat() gives them: at bytes 24 and 16
 * of struct stat on 64-bit ARM and of struct stat64 on 32-bit ARM. */
static int root_only(const char *path)
{
	unsigned long long st[32];
	unsigned int mode, uid;

	if (sys6(NR_FSTATAT, AT_FDCWD, (long)path, (long)st, 0x100 /* nofollow */, 0, 0) < 0)
		return 0;
	mode = *(unsigned int *)((char *)st + 16);
	uid = *(unsigned int *)((char *)st + 24);
	return uid == 0 && !(mode & 022);
}

static int read_note(u64 ino, struct slot *out)
{
	char path[64];
	u64 v[4];

	note_path(path, ino);
	if (!root_only(REGISTRY) || !root_only(path) || !read_numbers(path, v))
		return 0;
	out->pid = (int)v[0];
	out->start = v[1];
	out->dead = 0;
	out->inode = ino;
	return out->pid > 0 && out->start > 0;
}

/* The pipe FD stands for: our own slot, or, for one another process made,
 * COPY filled from its note. */
static struct slot *find(int fd, struct slot *copy)
{
	u64 ino = pipe_inode(fd);
	int i;

	if (!ino)
		return 0;
	for (i = 0; i < SLOTS; i++)
		if (__atomic_load_n(&slots[i].state, __ATOMIC_ACQUIRE) == 2 && slots[i].inode == ino)
			return &slots[i];
	return read_note(ino, copy) ? copy : 0;
}

/* Whether the slot's process still runs, marking it dead when not. */
static int alive(struct slot *s)
{
	if (__atomic_load_n(&s->dead, __ATOMIC_ACQUIRE))
		return 0;
	if (start_time(s->pid) == s->start)
		return 1;
	__atomic_store_n(&s->dead, 1, __ATOMIC_RELEASE);
	return 0;
}

static void *watch(void *arg)
{
	struct slot *s = arg;
	struct { long sec, nsec; } quarter;
	struct { int fd; short events, revents; } pfd;
	int signalled = 0;

	for (;;) {
		/* Set each time: ppoll() itself, unlike glibc's, writes the time
		 * that was left here, which is 0 once it has run out. */
		quarter.sec = 0;
		quarter.nsec = 250000000;
		pfd.fd = s->wfd;
		pfd.events = 0;
		pfd.revents = 0;
		/* POLLERR: no read end is open any more. */
		if (sys6(NR_PPOLL, (long)&pfd, 1, (long)&quarter, 0, 8, 0) > 0 &&
		    (pfd.revents & (POLLERR | POLLHUP | POLLNVAL)))
			break;
		if (!signalled && !alive(s)) {
			char c = 0;
			sys(NR_WRITE, s->wfd, &c, 1);
			signalled = 1;
		}
	}
	sys(NR_CLOSE, s->wfd, 0, 0);
	if (s->noted) {
		char path[64];
		note_path(path, s->inode);
		sys(NR_UNLINKAT, AT_FDCWD, path, 0);
	}
	__atomic_store_n(&s->state, 0, __ATOMIC_RELEASE);
	return 0;
}

static long emulate_pidfd_open(long pid, long flags)
{
	pthread_create_fn *create = LIBC(pthread_create_fn, "pthread_create");
	pthread_detach_fn *detach = LIBC(pthread_detach_fn, "pthread_detach");
	struct slot *s = 0;
	unsigned long thread;
	int fds[2], i, zero;
	u64 start;

	if (pid <= 0 || (flags & ~(long)(O_NONBLOCK | 0200 /* PIDFD_THREAD */)))
		return fail(EINVAL);
	start = start_time((int)pid);
	if (!start)
		return fail(ESRCH);
	if (!create || !detach)
		return fail(ENOSYS);
	for (i = 0; i < SLOTS && !s; i++) {
		zero = 0;
		if (__atomic_compare_exchange_n(&slots[i].state, &zero, 1, 0,
						__ATOMIC_ACQ_REL, __ATOMIC_RELAXED))
			s = &slots[i];
	}
	if (!s)
		return fail(EMFILE);
	if (sys(NR_PIPE2, fds, O_CLOEXEC, 0) < 0) {
		__atomic_store_n(&s->state, 0, __ATOMIC_RELEASE);
		return fail(EMFILE);
	}
	if (flags & O_NONBLOCK) {
		/* The read end only: F_GETFL (3), then F_SETFL (4). */
		long fl = sys(NR_FCNTL, fds[0], 3, 0);
		if (fl >= 0)
			sys(NR_FCNTL, fds[0], 4, fl | O_NONBLOCK);
	}
	s->pid = (int)pid;
	s->start = start;
	s->wfd = fds[1];
	s->inode = pipe_inode(fds[0]);
	s->noted = 0;
	if (s->inode)
		note(s);
	__atomic_store_n(&s->dead, 0, __ATOMIC_RELEASE);
	__atomic_store_n(&s->state, 2, __ATOMIC_RELEASE);
	if (!s->inode || create(&thread, 0, watch, s) != 0) {
		sys(NR_CLOSE, fds[0], 0, 0);
		sys(NR_CLOSE, fds[1], 0, 0);
		if (s->noted) {
			char path[64];
			note_path(path, s->inode);
			sys(NR_UNLINKAT, AT_FDCWD, path, 0);
		}
		__atomic_store_n(&s->state, 0, __ATOMIC_RELEASE);
		return fail(EMFILE);
	}
	detach(thread);
	return fds[0];
}

static long emulate_send_signal(long fd, long sig, long info, long flags)
{
	struct slot copy, *s = find((int)fd, &copy);
	long r;

	if (!s)
		return fail(EBADF);
	if (flags)
		return fail(EINVAL);
	if (!alive(s))
		return fail(ESRCH);
	if (info)
		r = sys(NR_RT_SIGQUEUEINFO, s->pid, sig, info);
	else
		r = sys(NR_KILL, s->pid, sig, 0);
	return r < 0 ? fail((int)-r) : 0;
}

/* Whether the kernel has pidfd_open(), found out once. */
static int kernel_has_pidfd(void)
{
	int k = __atomic_load_n(&kernel_pidfd, __ATOMIC_RELAXED);

	if (k < 0) {
		/* pidfd_open(our own process, 0): ENOSYS or a pidfd. */
		long r = sys(NR_PIDFD_OPEN, sys(NR_GETPID, 0, 0, 0), 0, 0);
		if (r >= 0)
			sys(NR_CLOSE, r, 0, 0);
		k = r == -ENOSYS ? 0 : 1;
		__atomic_store_n(&kernel_pidfd, k, __ATOMIC_RELAXED);
	}
	return k;
}

/* Whether a call from CALLER is ours to answer: the kernel has no
 * pidfd_open() and the caller is systemd's code. */
static int emulate(const void *caller)
{
	return !kernel_has_pidfd() && from_systemd(caller);
}

__attribute__((visibility("default")))
long syscall(long n, ...)
{
	syscall_fn *real = NEXT(syscall_fn, "syscall");
	long a[6];
	va_list ap;
	int i;

	va_start(ap, n);
	for (i = 0; i < 6; i++)
		a[i] = va_arg(ap, long);
	va_end(ap);

	if ((n == NR_PIDFD_OPEN || n == NR_PIDFD_SEND_SIGNAL) &&
	    emulate(__builtin_return_address(0))) {
		if (n == NR_PIDFD_OPEN)
			return emulate_pidfd_open(a[0], a[1]);
		return emulate_send_signal(a[0], a[1], a[2], a[3]);
	}
	if (!real)
		return fail(ENOSYS);
	return real(n, a[0], a[1], a[2], a[3], a[4], a[5]);
}

/* glibc 2.36 and newer have pidfd_open() and pidfd_send_signal(), and
 * systemd calls those when they are there (dlsym), not syscall(). */
typedef int pidfd_open_fn(int, unsigned int);
typedef int pidfd_send_signal_fn(int, int, void *, unsigned int);

__attribute__((visibility("default")))
int pidfd_open(int pid, unsigned int flags)
{
	pidfd_open_fn *real;

	if (emulate(__builtin_return_address(0)))
		return (int)emulate_pidfd_open(pid, flags);
	real = NEXT(pidfd_open_fn, "pidfd_open");
	if (!real)
		return (int)fail(ENOSYS);
	return real(pid, flags);
}

__attribute__((visibility("default")))
int pidfd_send_signal(int fd, int sig, void *info, unsigned int flags)
{
	pidfd_send_signal_fn *real;

	if (emulate(__builtin_return_address(0)))
		return (int)emulate_send_signal(fd, sig, (long)info, flags);
	real = NEXT(pidfd_send_signal_fn, "pidfd_send_signal");
	if (!real)
		return (int)fail(ENOSYS);
	return real(fd, sig, info, flags);
}

/* The process a pidfd of the kernel's stands for, from the "Pid:" line of
 * /proc/self/fdinfo/FD, or 0 (not a pidfd, or its process is gone). */
static long kernel_pidfd_pid(int fd)
{
	char path[48], buf[256];
	const char *q;
	char *p;
	long n, pid;
	int f;

	p = put_string(path, "/proc/self/fdinfo/");
	put_number(p, fd);
	f = (int)sys(NR_OPENAT, AT_FDCWD, path, O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return 0;
	n = sys(NR_READ, f, buf, sizeof(buf) - 1);
	sys(NR_CLOSE, f, 0, 0);
	if (n <= 0)
		return 0;
	buf[n] = 0;
	for (q = buf; *q; q++) {
		if ((q == buf || q[-1] == '\n') && q[0] == 'P' && q[1] == 'i' &&
		    q[2] == 'd' && q[3] == ':') {
			for (q += 4; *q == ' ' || *q == '\t'; q++)
				;
			for (pid = 0; *q >= '0' && *q <= '9'; q++)
				pid = pid * 10 + (*q - '0');
			return pid;
		}
	}
	return 0;
}

/* 1 once the kernel's waitid() is known not to take a pidfd. */
static int wait_by_pid;

__attribute__((visibility("default")))
int waitid(int idtype, unsigned int id, void *info, int options)
{
	waitid_fn *real = NEXT(waitid_fn, "waitid");
	errno_fn *loc;
	struct slot copy, *s;
	long pid;
	int r;

	if (!real)
		return (int)fail(ENOSYS);
	if (idtype != P_PIDFD)
		return real(idtype, id, info, options);
	if (__atomic_load_n(&kernel_pidfd, __ATOMIC_RELAXED) == 0 &&
	    (s = find((int)id, &copy)) != 0)
		return real(P_PID, (unsigned int)s->pid, info, options);
	/* The kernel's own pidfd. Android's kernels from 4.9 to 4.19 have
	 * pidfd_open() without waitid(P_PIDFD), which Linux has from 5.4 on:
	 * there the wait fails with EINVAL, the caller (GLib, for every
	 * child it watches) never takes the child's status, and the child
	 * stays a zombie. So then wait for the pidfd's process by its
	 * number. */
	if (!__atomic_load_n(&wait_by_pid, __ATOMIC_RELAXED)) {
		r = real(idtype, id, info, options);
		loc = LIBC(errno_fn, "__errno_location");
		if (r == 0 || !loc || *loc() != EINVAL)
			return r;
	}
	pid = kernel_pidfd_pid((int)id);
	if (pid <= 0)
		return (int)fail(EINVAL);
	__atomic_store_n(&wait_by_pid, 1, __ATOMIC_RELAXED);
	return real(P_PID, (unsigned int)pid, info, options);
}

/* A FILE that reads TEXT: a pipe holding it, or 0. */
static void *text_file(const char *text, long len, const char *mode)
{
	fdopen_fn *fdo = LIBC(fdopen_fn, "fdopen");
	int fds[2];
	void *f;

	if (!fdo || len >= 65536 || sys(NR_PIPE2, fds, O_CLOEXEC, 0) < 0)
		return 0;
	sys(NR_WRITE, fds[1], text, len);
	sys(NR_CLOSE, fds[1], 0, 0);
	f = fdo(fds[0], mode);
	if (!f)
		sys(NR_CLOSE, fds[0], 0, 0);
	return f;
}

/* A descriptor of a regular file that reads TEXT, or -1: a file of its own
 * in a folder kept in memory, with no name left (Linux 3.10 has no
 * memfd_create()). */
static int text_fd(const char *text, long len)
{
	static const char *const folders[] = { REGISTRY "/.", "/dev/shm/.trixie-pidfd-" };
	static int count;
	char path[96], *e;
	int f, i;

	for (i = 0; i < 2; i++) {
		e = put_number(put_string(path, folders[i]), sys(NR_GETPID, 0, 0, 0));
		put_number(put_string(e, "-"), __atomic_add_fetch(&count, 1, __ATOMIC_RELAXED));
		f = (int)sys6(NR_OPENAT, AT_FDCWD, (long)path,
			      O_RDWR | O_CREAT | O_EXCL | O_CLOEXEC | O_NOFOLLOW, 0600, 0, 0);
		if (f < 0)
			continue;
		sys(NR_UNLINKAT, AT_FDCWD, path, 0);
		/* Written at its start, so the place to read from stays there. */
		if (sys6(NR_PWRITE64, f, (long)text, len, 0, 0, 0) == len)
			return f;
		sys(NR_CLOSE, f, 0, 0);
	}
	return -1;
}

/* What /proc/self/fdinfo/FD holds for one of our pipes, its "Pid:" line as
 * the kernel gives for a pidfd, in TEXT (96 bytes): its length, or 0 when
 * PATH is not that. */
static long fdinfo(const char *path, char *text)
{
	static const char prefix[] = "/proc/self/fdinfo/";
	struct slot copy, *s;
	char *e;
	const char *p;
	int fd = 0, i;

	for (i = 0; prefix[i]; i++)
		if (path[i] != prefix[i])
			return 0;
	for (p = path + i; *p >= '0' && *p <= '9'; p++)
		fd = fd * 10 + (*p - '0');
	if (p == path + i || *p || kernel_has_pidfd() || !(s = find(fd, &copy)))
		return 0;
	e = put_string(text, "pos:\t0\nflags:\t02000002\nPid:\t");
	e = put_number(e, alive(s) ? s->pid : -1);
	e = put_string(e, "\n");
	return e - text;
}

/* /proc/PID/cgroup (or /proc/self/cgroup) with no "0:" line: the file
 * with "0::PATH" added, PATH from its "name=systemd" line. */
static void *proc_cgroup(const char *path, const char *mode, const void *caller)
{
	static const char marker[] = ":name=systemd:";
	char buf[8192];
	const char *p, *line, *group = 0;
	long n = 0, r, glen = 0;
	int f, i;

	if (path[0] != '/' || path[1] != 'p' || path[2] != 'r' || path[3] != 'o' ||
	    path[4] != 'c' || path[5] != '/')
		return 0;
	p = path + 6;
	if (p[0] == 's' && p[1] == 'e' && p[2] == 'l' && p[3] == 'f')
		p += 4;
	else if (*p >= '0' && *p <= '9')
		while (*p >= '0' && *p <= '9')
			p++;
	else
		return 0;
	if (p[0] != '/' || p[1] != 'c' || p[2] != 'g' || p[3] != 'r' || p[4] != 'o' ||
	    p[5] != 'u' || p[6] != 'p' || p[7])
		return 0;
	if (!from_systemd(caller))
		return 0;

	f = (int)sys(NR_OPENAT, AT_FDCWD, path, O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return 0;
	/* Room for the added line: at most half the buffer is read. */
	while (n < (long)sizeof(buf) / 2 &&
	       (r = sys(NR_READ, f, buf + n, sizeof(buf) / 2 - n)) > 0)
		n += r;
	sys(NR_CLOSE, f, 0, 0);
	if (n <= 0 || n >= (long)sizeof(buf) / 2)
		return 0;
	if (buf[n - 1] != '\n')
		buf[n++] = '\n';
	for (line = buf; line < buf + n; ) {
		const char *end = line;
		while (end < buf + n && *end != '\n')
			end++;
		if (line[0] == '0' && line[1] == ':')
			return 0;	/* the kernel's own unified line */
		for (p = line; p < end && *p != ':'; p++)
			;
		for (i = 0; p + i < end && marker[i] && p[i] == marker[i]; i++)
			;
		if (!marker[i]) {
			group = p + i;
			glen = end - group;
		}
		line = end + 1;
	}
	if (!group)
		return 0;
	{
		char *e = buf + n;
		e = put_string(e, "0::");
		for (i = 0; i < glen; i++)
			*e++ = group[i];
		*e++ = '\n';
		return text_file(buf, e - buf, mode);
	}
}

static void *special(const char *path, const char *mode, const void *caller)
{
	char text[96];
	long len;

	if (!path)
		return 0;
	len = fdinfo(path, text);
	return len ? text_file(text, len, mode) : proc_cgroup(path, mode, caller);
}

__attribute__((visibility("default")))
void *fopen(const char *path, const char *mode)
{
	void *f = special(path, mode, __builtin_return_address(0));
	fopen_fn *real;

	if (f)
		return f;
	real = NEXT(fopen_fn, "fopen");
	return real ? real(path, mode) : (void *)0;
}

__attribute__((visibility("default")))
void *fopen64(const char *path, const char *mode)
{
	void *f = special(path, mode, __builtin_return_address(0));
	fopen_fn *real;

	if (f)
		return f;
	real = NEXT(fopen_fn, "fopen64");
	return real ? real(path, mode) : (void *)0;
}

/* openat() of /proc/self/fdinfo/FD for one of our pipes, or -1. */
static int special_fd(const char *path, int flags)
{
	char text[96];
	long len;

	if (!path || (flags & (O_WRONLY | O_RDWR | O_CREAT)))
		return -1;
	len = fdinfo(path, text);
	return len ? text_fd(text, len) : -1;
}

/* The mode is passed on whether the caller gave one or not: the kernel
 * looks at it only for a file it makes. */
#define OPENAT(name) \
__attribute__((visibility("default"))) \
int name(int dir, const char *path, int flags, ...) \
{ \
	int f = special_fd(path, flags); \
	openat_fn *real; \
	unsigned int mode; \
	va_list ap; \
\
	if (f >= 0) \
		return f; \
	va_start(ap, flags); \
	mode = va_arg(ap, unsigned int); \
	va_end(ap); \
	real = NEXT(openat_fn, #name); \
	return real ? real(dir, path, flags, mode) : (int)fail(ENOSYS); \
}

OPENAT(openat)
OPENAT(openat64)
