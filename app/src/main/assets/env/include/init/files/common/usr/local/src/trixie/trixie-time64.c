/*
 * libtrixie-time64.so: waits with no end for a 32-bit ARM container on a
 * kernel older than 5.1.
 *
 * Debian's armhf programs are built with a 64-bit time_t. glibc waits on a
 * futex with the kernel's futex_time64 call, which Linux has from 5.1 on;
 * on an older kernel it falls back to the 32-bit call, and a deadline that
 * does not fit in 32 bits (after January 2038, or more than 68 years of a
 * monotonic clock) makes the wait fail at once with EOVERFLOW. Programs
 * that mean "wait until it happens" give such a deadline: Mesa's Vulkan
 * window code waits for its next image with one, so on a moto e20 (Linux
 * 4.14) every Vulkan window gave up before its first picture ("out of
 * date"), over and over.
 *
 * Here each of glibc's waits with a deadline takes one that does not fit
 * as the latest one that does, 2^31 - 1 seconds: still a wait with no end
 * for the program, and one the 32-bit call accepts. A deadline that fits is
 * passed on as it is.
 *
 * It is listed in the container's /etc/ld.so.preload on a 32-bit container
 * and a kernel older than 5.1. It links no C library (no DT_NEEDED): the
 * functions it passes the calls on to, glibc 2.34's, it finds with dlsym().
 */

typedef long long s64;

#define RTLD_NEXT ((void *)-1l)
#define LATEST 0x7fffffffll

extern void *dlsym(void *handle, const char *name);

/* glibc's struct __timespec64 on 32-bit ARM. */
struct timespec64 {
	s64 tv_sec;
	int tv_nsec;
	int pad;
};

static const struct timespec64 *fit(const struct timespec64 *t,
				    struct timespec64 *copy)
{
	if (!t || t->tv_sec <= LATEST)
		return t;
	copy->tv_sec = LATEST;
	copy->tv_nsec = 0;
	copy->pad = 0;
	return copy;
}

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

/* A wait whose deadline is its last argument, after N others. */
#define WAIT1(name)                                                         \
	__attribute__((visibility("default")))                              \
	int name(void *a, const struct timespec64 *t)                        \
	{                                                                    \
		typedef int fn(void *, const struct timespec64 *);           \
		struct timespec64 c;                                         \
		return NEXT(fn, #name)(a, fit(t, &c));                       \
	}
#define WAIT2(name, B)                                                      \
	__attribute__((visibility("default")))                              \
	int name(void *a, B b, const struct timespec64 *t)                   \
	{                                                                    \
		typedef int fn(void *, B, const struct timespec64 *);        \
		struct timespec64 c;                                         \
		return NEXT(fn, #name)(a, b, fit(t, &c));                    \
	}
#define WAIT3(name, B, C)                                                   \
	__attribute__((visibility("default")))                              \
	int name(void *a, B b, C k, const struct timespec64 *t)              \
	{                                                                    \
		typedef int fn(void *, B, C, const struct timespec64 *);     \
		struct timespec64 c;                                         \
		return NEXT(fn, #name)(a, b, k, fit(t, &c));                 \
	}

/* pthread_cond_timedwait(), pthread_cond_clockwait() */
WAIT2(__pthread_cond_timedwait64, void *)
WAIT3(__pthread_cond_clockwait64, void *, int)
/* pthread_mutex_timedlock(), pthread_mutex_clocklock() */
WAIT1(__pthread_mutex_timedlock64)
WAIT2(__pthread_mutex_clocklock64, int)
/* pthread_rwlock_timed*lock(), pthread_rwlock_clock*lock() */
WAIT1(__pthread_rwlock_timedrdlock64)
WAIT1(__pthread_rwlock_timedwrlock64)
WAIT2(__pthread_rwlock_clockrdlock64, int)
WAIT2(__pthread_rwlock_clockwrlock64, int)
/* sem_timedwait(), sem_clockwait() */
WAIT1(__sem_timedwait64)
WAIT2(__sem_clockwait64, int)
/* C11's cnd_timedwait() and mtx_timedlock() */
WAIT2(__cnd_timedwait64, void *)
WAIT1(__mtx_timedlock64)

/* pthread_timedjoin_np(), pthread_clockjoin_np(): the thread is a number. */
__attribute__((visibility("default")))
int __pthread_timedjoin_np64(unsigned long th, void **ret,
			     const struct timespec64 *t)
{
	typedef int fn(unsigned long, void **, const struct timespec64 *);
	struct timespec64 c;

	return NEXT(fn, "__pthread_timedjoin_np64")(th, ret, fit(t, &c));
}

__attribute__((visibility("default")))
int __pthread_clockjoin_np64(unsigned long th, void **ret, int clock,
			     const struct timespec64 *t)
{
	typedef int fn(unsigned long, void **, int, const struct timespec64 *);
	struct timespec64 c;

	return NEXT(fn, "__pthread_clockjoin_np64")(th, ret, clock, fit(t, &c));
}
