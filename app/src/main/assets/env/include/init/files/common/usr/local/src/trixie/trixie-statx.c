/*
 * libtrixie-statx.so: statx() with the mount ID on kernels older than 5.8.
 *
 * statx() returns a file's mount ID (STATX_MNT_ID) from Linux 5.8 on, and
 * Debian forky's systemd (262 and newer) requires it: its programs look a
 * path up one directory at a time and compare mount IDs on the way, and
 * stop with "Protocol driver not attached" (EUNATCH) when statx() leaves
 * the ID out. That stops systemd-sysusers and systemd-tmpfiles, which many
 * packages run as they are installed, and systemd's own setup. Android
 * phones and tablets run older kernels (3.10 to 5.4 on the devices Trixie
 * is tried on), so without this no package upgrade to forky can finish.
 *
 * This statx() calls the C library's, and when the caller asked for
 * STATX_MNT_ID and the kernel did not give it, it finds the ID the way
 * systemd did before 262, and as /proc/self/mountinfo numbers mounts:
 *
 *   1. the "mnt_id:" line of /proc/self/fdinfo for the file (Linux 3.15),
 *   2. name_to_handle_at(), which says the mount ID even when its handle
 *      buffer is too small (Linux 2.6.39; not every file system has file
 *      handles),
 *   3. the mount in /proc/self/mountinfo with the file's device number,
 *      from the table an earlier call read when it has the device,
 *   4. failing all of those, a number made from the device number, with
 *      bit 62 set so it is never a real mount ID.
 *
 * Every other call, and every call on a kernel that gives the ID itself,
 * gets the C library's answer unchanged.
 *
 * It is listed in the container's /etc/ld.so.preload, so every program
 * that calls statx() through its C library gets this one. It links no C
 * library (no DT_NEEDED): the only thing it takes from the program's is
 * dlsym(), to find the C library's statx(), which glibc 2.34 and newer
 * and musl have in libc itself. It never touches errno, so a failed
 * statx() keeps the C library's.
 */

typedef unsigned char u8;
typedef unsigned short u16;
typedef unsigned int u32;
typedef unsigned long long u64;
typedef long long s64;

struct statx_timestamp {
	s64 tv_sec;
	u32 tv_nsec;
	int reserved;
};

struct statx {
	u32 stx_mask;
	u32 stx_blksize;
	u64 stx_attributes;
	u32 stx_nlink;
	u32 stx_uid;
	u32 stx_gid;
	u16 stx_mode;
	u16 spare0;
	u64 stx_ino;
	u64 stx_size;
	u64 stx_blocks;
	u64 stx_attributes_mask;
	struct statx_timestamp stx_atime, stx_btime, stx_ctime, stx_mtime;
	u32 stx_rdev_major;
	u32 stx_rdev_minor;
	u32 stx_dev_major;
	u32 stx_dev_minor;
	u64 stx_mnt_id;
	u64 spare2[13];
};

#define STATX_MNT_ID 0x1000u
#define STATX_MNT_ID_UNIQUE 0x4000u
#define AT_FDCWD (-100)
#define AT_SYMLINK_NOFOLLOW 0x100
#define AT_SYMLINK_FOLLOW 0x400
#define AT_EMPTY_PATH 0x1000
/* The same values on 32-bit and 64-bit ARM. */
#define O_RDONLY 0
#define O_NOFOLLOW 0100000
#define O_CLOEXEC 02000000
#define O_PATH 010000000
#define ENOSYS 38
#define EOVERFLOW 75
#define RTLD_NEXT ((void *)-1l)

#if defined(__aarch64__)
#define NR_READ 63
#define NR_CLOSE 57
#define NR_OPENAT 56
#define NR_NAME_TO_HANDLE_AT 264
#define NR_READLINKAT 78
#define NR_STATX 291

static long sys5(long n, long a, long b, long c, long d, long e)
{
	register long x8 __asm__("x8") = n;
	register long x0 __asm__("x0") = a;
	register long x1 __asm__("x1") = b;
	register long x2 __asm__("x2") = c;
	register long x3 __asm__("x3") = d;
	register long x4 __asm__("x4") = e;
	__asm__ volatile("svc 0"
			 : "+r"(x0)
			 : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4)
			 : "memory");
	return x0;
}
#elif defined(__arm__)
#define NR_READ 3
#define NR_CLOSE 6
#define NR_OPENAT 322
#define NR_NAME_TO_HANDLE_AT 370
#define NR_READLINKAT 332
#define NR_STATX 397

static long sys5(long n, long a, long b, long c, long d, long e)
{
	register long r7 __asm__("r7") = n;
	register long r0 __asm__("r0") = a;
	register long r1 __asm__("r1") = b;
	register long r2 __asm__("r2") = c;
	register long r3 __asm__("r3") = d;
	register long r4 __asm__("r4") = e;
	__asm__ volatile("svc 0"
			 : "+r"(r0)
			 : "r"(r7), "r"(r1), "r"(r2), "r"(r3), "r"(r4)
			 : "memory");
	return r0;
}
#else
#error "32-bit or 64-bit ARM only"
#endif

extern void *dlsym(void *handle, const char *name);

typedef int statx_fn(int, const char *, int, unsigned int, struct statx *);

static int sys_open(int dirfd, const char *path, int flags)
{
	return (int)sys5(NR_OPENAT, dirfd, (long)path, flags, 0, 0);
}

static void sys_close(int fd)
{
	sys5(NR_CLOSE, fd, 0, 0, 0, 0);
}

/* Reads up to size - 1 bytes of the file at the start of buf, ends them
 * with a 0 and returns how many, or -1. */
static long read_all(int fd, char *buf, long size)
{
	long n = 0, r;

	while (n < size - 1) {
		r = sys5(NR_READ, fd, (long)(buf + n), size - 1 - n, 0, 0);
		if (r < 0)
			return -1;
		if (r == 0)
			break;
		n += r;
	}
	buf[n] = 0;
	return n;
}

/* Reads a decimal number at *p and moves p past it. */
static u64 number(const char **p)
{
	u64 v = 0;

	while (**p >= '0' && **p <= '9')
		v = v * 10 + (u64)(*(*p)++ - '0');
	return v;
}

/* 1. The "mnt_id:" line of /proc/self/fdinfo/FD. */
static int mnt_id_fdinfo(int fd, u64 *id)
{
	char path[40] = "/proc/self/fdinfo/";
	char digits[12], buf[1024];
	const char *p;
	int i = 18, n = 0, f;

	do {
		digits[n++] = (char)('0' + fd % 10);
		fd /= 10;
	} while (fd > 0);
	while (n > 0)
		path[i++] = digits[--n];
	path[i] = 0;

	f = sys_open(AT_FDCWD, path, O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return -1;
	n = (int)read_all(f, buf, sizeof(buf));
	sys_close(f);
	if (n <= 0)
		return -1;
	for (p = buf; *p; p++) {
		if ((p == buf || p[-1] == '\n') && p[0] == 'm' && p[1] == 'n' &&
		    p[2] == 't' && p[3] == '_' && p[4] == 'i' && p[5] == 'd' && p[6] == ':') {
			p += 7;
			while (*p == ' ' || *p == '\t')
				p++;
			if (*p < '0' || *p > '9')
				return -1;
			*id = number(&p);
			return 0;
		}
	}
	return -1;
}

/* 2. name_to_handle_at(), with no room for the handle: the kernel still
 * says the mount ID, and EOVERFLOW. */
static int mnt_id_handle(int dirfd, const char *path, int flags, u64 *id)
{
	struct {
		u32 handle_bytes;
		int handle_type;
		u8 f_handle[8];
	} h = { 0, 0, { 0 } };
	int mnt = -1;
	long r;

	r = sys5(NR_NAME_TO_HANDLE_AT, dirfd, (long)path, (long)&h, (long)&mnt, flags);
	if ((r == 0 || r == -EOVERFLOW) && mnt >= 0) {
		*id = (u64)mnt;
		return 0;
	}
	return -1;
}

/* 3. The last mount in /proc/self/mountinfo with this device number. A
 * line starts "ID PARENT MAJOR:MINOR ". */
static int mnt_id_mountinfo(u32 major, u32 minor, u64 *id)
{
	char buf[1024];
	u64 v = 0, mid = 0, maj = 0;
	int f, field = 0, skip = 0, found = -1;
	long n, i;

	f = sys_open(AT_FDCWD, "/proc/self/mountinfo", O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return -1;
	while ((n = sys5(NR_READ, f, (long)buf, sizeof(buf), 0, 0)) > 0) {
		for (i = 0; i < n; i++) {
			char c = buf[i];

			if (c == '\n') {
				field = 0;
				v = 0;
				skip = 0;
			} else if (skip) {
				continue;
			} else if (c >= '0' && c <= '9') {
				v = v * 10 + (u64)(c - '0');
			} else if (field == 0 && c == ' ') {
				mid = v;
				v = 0;
				field = 1;
			} else if (field == 1 && c == ' ') {
				v = 0;
				field = 2;
			} else if (field == 2 && c == ':') {
				maj = v;
				v = 0;
				field = 3;
			} else {
				if (field == 3 && c == ' ' && maj == major && v == minor) {
					*id = mid;
					found = 0;
				}
				skip = 1;
			}
		}
	}
	sys_close(f);
	return found;
}

/* 3, from the mount table an earlier call read. A program that looks up
 * many paths read the whole table each time: the X server, through
 * libudev, does thousands of times as it starts, and on a slow device the
 * kernel takes about a millisecond to write the table out. The table read
 * last is kept (each device with its last mount, as above) with the mount
 * namespace it was read in, and is read again when the namespace differs
 * or the device is not in it, so a mount made since is found. A call while
 * another thread or a signal handler is in here reads the table itself. */
#define KEPT_MAX 256

static struct {
	u32 major, minor;
	u64 id;
} kept[KEPT_MAX];
static int kept_n = -1;
static char kept_ns[64];
static long kept_ns_len = -1;
static char kept_busy;

/* Reads the whole table into kept[]; -1 when it cannot or it is too long. */
static int kept_read(void)
{
	char buf[1024];
	u64 v = 0, mid = 0, maj = 0;
	int f, field = 0, skip = 0, n_kept = 0, j;
	long n, i;

	kept_n = -1;
	f = sys_open(AT_FDCWD, "/proc/self/mountinfo", O_RDONLY | O_CLOEXEC);
	if (f < 0)
		return -1;
	while ((n = sys5(NR_READ, f, (long)buf, sizeof(buf), 0, 0)) > 0) {
		for (i = 0; i < n; i++) {
			char c = buf[i];

			if (c == '\n') {
				field = 0;
				v = 0;
				skip = 0;
			} else if (skip) {
				continue;
			} else if (c >= '0' && c <= '9') {
				v = v * 10 + (u64)(c - '0');
			} else if (field == 0 && c == ' ') {
				mid = v;
				v = 0;
				field = 1;
			} else if (field == 1 && c == ' ') {
				v = 0;
				field = 2;
			} else if (field == 2 && c == ':') {
				maj = v;
				v = 0;
				field = 3;
			} else {
				if (field == 3 && c == ' ') {
					for (j = 0; j < n_kept; j++)
						if (kept[j].major == maj && kept[j].minor == v)
							break;
					if (j == KEPT_MAX) {
						sys_close(f);
						return -1;
					}
					kept[j].major = (u32)maj;
					kept[j].minor = (u32)v;
					kept[j].id = mid;
					if (j == n_kept)
						n_kept++;
				}
				skip = 1;
			}
		}
	}
	sys_close(f);
	if (n < 0)
		return -1;
	kept_n = n_kept;
	return 0;
}

static int kept_find(u32 major, u32 minor, u64 *id)
{
	int j;

	for (j = 0; j < kept_n; j++) {
		if (kept[j].major == major && kept[j].minor == minor) {
			*id = kept[j].id;
			return 0;
		}
	}
	return -1;
}

static int mnt_id_kept(u32 major, u32 minor, u64 *id)
{
	char ns[64];
	long len, i;
	int same, r = -1;

	if (__atomic_test_and_set(&kept_busy, __ATOMIC_ACQUIRE))
		return mnt_id_mountinfo(major, minor, id);

	len = sys5(NR_READLINKAT, AT_FDCWD, (long)"/proc/self/ns/mnt", (long)ns, sizeof(ns), 0);
	if (len < 0)
		len = 0;
	same = kept_n >= 0 && len == kept_ns_len;
	for (i = 0; same && i < len; i++)
		same = ns[i] == kept_ns[i];

	if (same)
		r = kept_find(major, minor, id);
	if (r != 0 && kept_read() == 0) {
		for (i = 0; i < len; i++)
			kept_ns[i] = ns[i];
		kept_ns_len = len;
		r = kept_find(major, minor, id);
	} else if (r != 0) {
		r = mnt_id_mountinfo(major, minor, id);
	}

	__atomic_clear(&kept_busy, __ATOMIC_RELEASE);
	return r;
}

static u64 mount_id(int dirfd, const char *path, int flags, const struct statx *sx)
{
	int empty = !path || !*path, fd;
	u64 id = 0;

	if (empty && (flags & AT_EMPTY_PATH) && dirfd >= 0) {
		if (mnt_id_fdinfo(dirfd, &id) == 0)
			return id;
	} else {
		fd = sys_open(dirfd, empty ? "." : path,
			      O_PATH | O_CLOEXEC | ((flags & AT_SYMLINK_NOFOLLOW) ? O_NOFOLLOW : 0));
		if (fd >= 0) {
			int r = mnt_id_fdinfo(fd, &id);
			sys_close(fd);
			if (r == 0)
				return id;
		}
	}

	if (mnt_id_handle(dirfd, empty ? "" : path,
			  (empty ? AT_EMPTY_PATH : 0) |
				  ((flags & AT_SYMLINK_NOFOLLOW) ? 0 : AT_SYMLINK_FOLLOW),
			  &id) == 0)
		return id;

	if (mnt_id_kept(sx->stx_dev_major, sx->stx_dev_minor, &id) == 0)
		return id;

	return (1ull << 62) | ((u64)sx->stx_dev_major << 32) | sx->stx_dev_minor;
}

__attribute__((visibility("default")))
int statx(int dirfd, const char *path, int flags, unsigned int mask, struct statx *sx)
{
	static statx_fn *real;
	int r;

	if (!real)
		real = (statx_fn *)dlsym(RTLD_NEXT, "statx");
	if (real) {
		r = real(dirfd, path, flags, mask, sx);
	} else {
		/* No C library statx() to call: the system call, without errno. */
		long k = sys5(NR_STATX, dirfd, (long)path, flags, mask, (long)sx);
		r = k < 0 ? -1 : 0;
	}

	if (r == 0 && (mask & STATX_MNT_ID) &&
	    !(sx->stx_mask & (STATX_MNT_ID | STATX_MNT_ID_UNIQUE))) {
		sx->stx_mnt_id = mount_id(dirfd, path, flags, sx);
		sx->stx_mask |= STATX_MNT_ID;
	}
	return r;
}
