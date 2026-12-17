/*
 * libtrixie-lock.so: systemd's file locks on kernels older than 3.15.
 *
 * systemd locks a file with an "open file description" lock
 * (fcntl(F_OFD_SETLKW)), which Linux has from 3.15 on. An older kernel
 * does not know the command and answers EINVAL, and systemd has no other
 * way: systemd-sysusers, which takes the lock of /etc/passwd before it
 * looks whether a package's user is there, stops with "Failed to take
 * /etc/passwd lock: Invalid argument". Packages run it as they are
 * installed, so every upgrade of dbus or openssh-server failed on a device
 * with a 3.10 or 3.14 kernel, and left the package half configured.
 *
 * Here a lock the kernel refuses that way is asked for again as the lock
 * every kernel has, the process's own (F_SETLKW, F_SETLK and F_GETLK). The
 * two exclude each other and take the same struct, so the file is locked
 * against every other program as before. They differ in what ends them: a
 * process's lock goes when the process closes any descriptor of the file,
 * and does not go to a child, where the other belongs to the open file.
 *
 * So only calls from systemd's own code are answered, a caller whose file
 * (dladdr) has "systemd" in its name (libsystemd-shared, libsystemd.so.0
 * and systemd's programs): it opens a lock's file once and holds it. Other
 * programs get the kernel's answer and keep their own fallbacks, which may
 * rely on what a process's lock does not do.
 *
 * It is listed in the container's /etc/ld.so.preload on a kernel older
 * than 3.15 only. It links no C library (no DT_NEEDED): the functions it
 * passes calls on to, in glibc 2.34 and newer all in libc itself, it finds
 * with dlsym(). systemd calls fcntl64() in a 64-bit container and
 * __fcntl_time64() in a 32-bit one, which are one function in glibc.
 */

#define RTLD_NEXT ((void *)-1l)
#define EINVAL 22

#define F_OFD_GETLK 36
#define F_OFD_SETLK 37
#define F_OFD_SETLKW 38

/* The process's own locks, with the same struct (flock64). */
#if defined(__aarch64__)
#define F_GETLK64 5
#elif defined(__arm__)
#define F_GETLK64 12
#else
#error "libtrixie-lock: arm64 and armhf only"
#endif

typedef struct {
	const char *dli_fname;
	void *dli_fbase;
	const char *dli_sname;
	void *dli_saddr;
} dl_info;

typedef int fcntl_fn(int, int, ...);
typedef int dladdr_fn(const void *, dl_info *);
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

static int from_systemd(const void *caller)
{
	dladdr_fn *da = NEXT(dladdr_fn, "dladdr");
	dl_info info = { 0, 0, 0, 0 };
	const char *p, *a, *b;

	if (!da || !da(caller, &info) || !info.dli_fname)
		return 0;
	for (p = info.dli_fname; *p; p++) {
		for (a = p, b = "systemd"; *b && *a == *b; a++, b++)
			;
		if (!*b)
			return 1;
	}
	return 0;
}

static int lock(int fd, int cmd, void *arg, const void *caller)
{
	fcntl_fn *real = NEXT(fcntl_fn, "fcntl64");
	errno_fn *loc;
	int *err, before, r;

	if (cmd < F_OFD_GETLK || cmd > F_OFD_SETLKW)
		return real(fd, cmd, arg);

	loc = NEXT(errno_fn, "__errno_location");
	err = loc();
	before = *err;
	r = real(fd, cmd, arg);
	if (r != -1 || *err != EINVAL || !from_systemd(caller))
		return r;
	*err = before;
	return real(fd, cmd - F_OFD_GETLK + F_GETLK64, arg);
}

/* fcntl()'s third argument is a number or a pointer, or not there: it is
 * passed on as it came, as glibc does. */
#define FCNTL(name)                                                         \
	__attribute__((visibility("default")))                              \
	int name(int fd, int cmd, ...)                                       \
	{                                                                    \
		__builtin_va_list ap;                                        \
		void *arg;                                                   \
		__builtin_va_start(ap, cmd);                                 \
		arg = __builtin_va_arg(ap, void *);                          \
		__builtin_va_end(ap);                                        \
		return lock(fd, cmd, arg, __builtin_return_address(0));      \
	}

FCNTL(fcntl64)
FCNTL(__fcntl_time64)
