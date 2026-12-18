/*
 * libgetentropy_shim.so: getentropy() on kernels older than 3.17.
 *
 * glibc's getentropy() asks the getrandom() system call, which Linux has
 * from 3.17 on, and has no other way: on an older kernel it fails with
 * ENOSYS, and a program that needs randomness to start ends there. Every
 * kernel has /dev/urandom, which gives the same randomness.
 *
 * This getentropy() asks getrandom() too, and reads /dev/urandom where the
 * kernel says it has no such call. Otherwise it is glibc's: at most 256
 * bytes (EIO for more), all of them or a failure, and the kernel's answer
 * to any other mistake, as EFAULT for memory that is not the program's.
 *
 * A program that has shut itself in a sandbox may not be able to open
 * /dev/urandom; it gets a failure, with what open() said. arc4random(),
 * which may not fail, is libtrixie-random.so's (contrib/random).
 *
 * It is listed in the armhf image's /etc/ld.so.preload, so every program
 * that calls getentropy() through its C library gets this one. It links no
 * C library (no DT_NEEDED), makes its system calls itself, and takes only
 * __errno_location() from the program's. They are those Linux 3.10 has.
 */

typedef unsigned char u8;
typedef unsigned long size_t;

#define AT_FDCWD (-100)
#define O_RDONLY 0
#define O_CLOEXEC 02000000
#define EINTR 4
#define EIO 5
#define ENOSYS 38
#define MOST 256

#if defined(__arm__)
#define NR_READ 3
#define NR_CLOSE 6
#define NR_OPENAT 322
#define NR_GETRANDOM 384

static long sys3(long n, long a, long b, long c)
{
	register long r7 __asm__("r7") = n;
	register long r0 __asm__("r0") = a;
	register long r1 __asm__("r1") = b;
	register long r2 __asm__("r2") = c;
	__asm__ volatile("svc 0" : "+r"(r0) : "r"(r7), "r"(r1), "r"(r2) : "memory");
	return r0;
}
#else
#error "32-bit ARM only"
#endif

extern int *__errno_location(void);

static int fail(long error)
{
	*__errno_location() = (int)error;
	return -1;
}

/* LEN bytes in BUF, from getrandom() or, with a file, from FD: 0, or the
 * kernel's error as it gives it, below 0. */
static long fill(int from_file, long fd, u8 *buf, size_t len)
{
	size_t got = 0;
	long n;

	while (got < len) {
		if (from_file)
			n = sys3(NR_READ, fd, (long)(buf + got), (long)(len - got));
		else
			n = sys3(NR_GETRANDOM, (long)(buf + got), (long)(len - got), 0);
		if (n > 0)
			got += (size_t)n;
		else if (n == 0)
			return -EIO;
		else if (n != -EINTR)
			return n;
	}
	return 0;
}

__attribute__((visibility("default"))) int getentropy(void *buf, size_t len)
{
	long error, fd;

	if (len > MOST)
		return fail(EIO);
	error = fill(0, 0, buf, len);
	if (error == -ENOSYS) {
		fd = sys3(NR_OPENAT, AT_FDCWD, (long)"/dev/urandom", O_RDONLY | O_CLOEXEC);
		if (fd < 0)
			return fail(-fd);
		error = fill(1, fd, buf, len);
		sys3(NR_CLOSE, fd, 0, 0);
	}
	return error ? fail(-error) : 0;
}
