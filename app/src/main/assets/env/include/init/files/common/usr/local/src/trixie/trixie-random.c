/*
 * libtrixie-random.so: arc4random() on kernels older than 3.17.
 *
 * glibc 2.36 and newer have arc4random(), arc4random_buf() and
 * arc4random_uniform(), and take their randomness from the getrandom()
 * system call, which Linux has from 3.17 on. On an older kernel glibc opens
 * /dev/urandom instead, at each call. A program that has shut itself in a
 * sandbox before it asks cannot open the file, and glibc then ends it
 * ("Fatal glibc error: cannot get entropy for arc4random"). OpenSSH's
 * sshd-auth does that: it calls arc4random() inside its seccomp sandbox, so
 * every SSH connection closed before the key exchange, on phones and boxes
 * with a 3.10 or 3.14 kernel.
 *
 * These three take their randomness, at every call, from a ChaCha20 key
 * this library takes from the kernel before the program runs (a
 * constructor, so before any sandbox), as OpenBSD's arc4random does:
 *
 *   - Each call makes ChaCha20 blocks under the key, gives them, and makes
 *     the next key from the following block (fast key erasure), so what was
 *     given cannot be worked back from the key the process holds now.
 *   - In a new process (a fork: the process ID changed) the key is mixed
 *     with new randomness from the kernel first, so parent and child give
 *     different numbers; where the child cannot open /dev/urandom (a
 *     sandbox), its process ID and the time are mixed in instead.
 *   - After every 1.5 MB given, new randomness from the kernel is mixed in,
 *     when the process can still open /dev/urandom.
 *
 * Randomness from the kernel is getrandom() where the kernel has it, else
 * /dev/urandom. It is listed in the container's /etc/ld.so.preload on a
 * kernel without getrandom(). It links no C library (no DT_NEEDED) and
 * takes nothing from the program's: its system calls are made directly and
 * are those Linux 3.10 has. It is thread-safe (a spin lock).
 */

/* The compiler would make calls to memcpy() and memset() of the loops
 * below, which this library, linked with nothing, does not have. */
#pragma GCC optimize("no-tree-loop-distribute-patterns")

typedef unsigned int u32;
typedef unsigned long long u64;
typedef unsigned char u8;
typedef unsigned long size_t;

#define AT_FDCWD (-100)
#define O_RDONLY 0
#define O_CLOEXEC 02000000
#define EINTR 4
#define GRND_NONBLOCK 1
#define CLOCK_MONOTONIC 1

#if defined(__aarch64__)
#define NR_OPENAT 56
#define NR_CLOSE 57
#define NR_READ 63
#define NR_GETPID 172
#define NR_GETRANDOM 278
#define NR_CLOCK_GETTIME 113

static long sys3(long n, long a, long b, long c)
{
	register long x8 __asm__("x8") = n;
	register long x0 __asm__("x0") = a;
	register long x1 __asm__("x1") = b;
	register long x2 __asm__("x2") = c;
	__asm__ volatile("svc 0" : "+r"(x0) : "r"(x8), "r"(x1), "r"(x2) : "memory");
	return x0;
}
#elif defined(__arm__)
#define NR_READ 3
#define NR_CLOSE 6
#define NR_GETPID 20
#define NR_CLOCK_GETTIME 263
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
#error "32-bit or 64-bit ARM only"
#endif

/* --- randomness from the kernel ------------------------------------------ */

/* 1 while getrandom() may be there, 0 once the kernel said it is not. */
static int have_getrandom = 1;

/* LEN bytes from the kernel in BUF: 0, or -1 if it cannot give them now. */
static int kernel_bytes(u8 *buf, size_t len)
{
	size_t got = 0;
	long n, fd;

	while (have_getrandom && got < len) {
		n = sys3(NR_GETRANDOM, (long)(buf + got), (long)(len - got), 0);
		if (n > 0)
			got += (size_t)n;
		else if (n != -EINTR)
			have_getrandom = 0;
	}
	if (got == len)
		return 0;
	fd = sys3(NR_OPENAT, AT_FDCWD, (long)"/dev/urandom", O_RDONLY | O_CLOEXEC);
	if (fd < 0)
		return -1;
	while (got < len) {
		n = sys3(NR_READ, fd, (long)(buf + got), (long)(len - got));
		if (n > 0)
			got += (size_t)n;
		else if (n != -EINTR)
			break;
	}
	sys3(NR_CLOSE, fd, 0, 0);
	return got == len ? 0 : -1;
}

/* --- ChaCha20 -------------------------------------------------------------- */

#define ROTL(v, c) (((v) << (c)) | ((v) >> (32 - (c))))
#define QR(a, b, c, d)                                          \
	do {                                                    \
		a += b; d ^= a; d = ROTL(d, 16);                \
		c += d; b ^= c; b = ROTL(b, 12);                \
		a += b; d ^= a; d = ROTL(d, 8);                 \
		c += d; b ^= c; b = ROTL(b, 7);                 \
	} while (0)

#define KEY_LEN 32
#define NONCE_LEN 8
#define SEED_LEN (KEY_LEN + NONCE_LEN)
#define BLOCK 64
/* New randomness from the kernel after this much given. */
#define RESEED_AFTER (1536 * 1024)

static struct {
	u32 key[8];
	u32 nonce[2];
	u64 given;
	long pid;
	int seeded;
} st;

static int lock;

static u32 load32(const u8 *p)
{
	return (u32)p[0] | (u32)p[1] << 8 | (u32)p[2] << 16 | (u32)p[3] << 24;
}

static void store32(u8 *p, u32 v)
{
	p[0] = (u8)v;
	p[1] = (u8)(v >> 8);
	p[2] = (u8)(v >> 16);
	p[3] = (u8)(v >> 24);
}

static void chacha_block(u8 out[BLOCK], u64 counter)
{
	u32 in[16], x[16];
	int i;

	in[0] = 0x61707865;
	in[1] = 0x3320646e;
	in[2] = 0x79622d32;
	in[3] = 0x6b206574;
	for (i = 0; i < 8; i++)
		in[4 + i] = st.key[i];
	in[12] = (u32)counter;
	in[13] = (u32)(counter >> 32);
	in[14] = st.nonce[0];
	in[15] = st.nonce[1];
	for (i = 0; i < 16; i++)
		x[i] = in[i];
	for (i = 0; i < 10; i++) {
		QR(x[0], x[4], x[8], x[12]);
		QR(x[1], x[5], x[9], x[13]);
		QR(x[2], x[6], x[10], x[14]);
		QR(x[3], x[7], x[11], x[15]);
		QR(x[0], x[5], x[10], x[15]);
		QR(x[1], x[6], x[11], x[12]);
		QR(x[2], x[7], x[8], x[13]);
		QR(x[3], x[4], x[9], x[14]);
	}
	for (i = 0; i < 16; i++)
		store32(out + 4 * i, x[i] + in[i]);
}

static void wipe(void *p, size_t len)
{
	volatile u8 *v = p;

	while (len--)
		*v++ = 0;
}

/* A new key and nonce from the current ones, mixed with SEED_LEN bytes of
 * MIX (none if null). */
static void rekey(const u8 *mix)
{
	u8 b[BLOCK];
	int i;

	chacha_block(b, ~0ull);
	if (mix)
		for (i = 0; i < SEED_LEN; i++)
			b[i] ^= mix[i];
	for (i = 0; i < 8; i++)
		st.key[i] = load32(b + 4 * i);
	st.nonce[0] = load32(b + KEY_LEN);
	st.nonce[1] = load32(b + KEY_LEN + 4);
	wipe(b, sizeof(b));
}

/* Mixes in new randomness from the kernel, or, failing that, at least what
 * tells this process from its parent. */
static void reseed(long pid)
{
	u8 seed[SEED_LEN];
	long ts[2] = { 0, 0 };
	int i;

	if (kernel_bytes(seed, sizeof(seed)) != 0) {
		sys3(NR_CLOCK_GETTIME, CLOCK_MONOTONIC, (long)ts, 0);
		for (i = 0; i < SEED_LEN; i++)
			seed[i] = 0;
		store32(seed, (u32)pid);
		store32(seed + 4, (u32)ts[0]);
		store32(seed + 8, (u32)ts[1]);
	}
	rekey(seed);
	wipe(seed, sizeof(seed));
	st.pid = pid;
	st.given = 0;
	st.seeded = 1;
}

/* Before the program runs, and so before any sandbox it shuts itself in. */
__attribute__((constructor)) static void trixie_random_init(void)
{
	reseed(sys3(NR_GETPID, 0, 0, 0));
}

static void take_lock(void)
{
	while (__atomic_test_and_set(&lock, __ATOMIC_ACQUIRE))
		;
}

static void drop_lock(void)
{
	__atomic_clear(&lock, __ATOMIC_RELEASE);
}

static void fill(u8 *buf, size_t len)
{
	u8 b[BLOCK];
	u64 counter = 0;
	long pid = sys3(NR_GETPID, 0, 0, 0);
	size_t i, n;

	if (!st.seeded || pid != st.pid || st.given >= RESEED_AFTER)
		reseed(pid);
	while (len > 0) {
		chacha_block(b, counter++);
		n = len < BLOCK ? len : BLOCK;
		for (i = 0; i < n; i++)
			buf[i] = b[i];
		buf += n;
		len -= n;
		st.given += n;
	}
	wipe(b, sizeof(b));
	rekey(0);
}

__attribute__((visibility("default")))
void arc4random_buf(void *buf, size_t len)
{
	take_lock();
	fill(buf, len);
	drop_lock();
}

__attribute__((visibility("default")))
u32 arc4random(void)
{
	u8 b[4];

	arc4random_buf(b, sizeof(b));
	return load32(b);
}

/* N modulo D, without the C library's division helpers, which a 32-bit ARM
 * core without a divide instruction would call. */
static u32 mod32(u32 n, u32 d)
{
	u32 r = 0;
	int i;

	for (i = 31; i >= 0; i--) {
		r = (r << 1) | ((n >> i) & 1);
		if (r >= d)
			r -= d;
	}
	return r;
}

/* Uniform in [0, BOUND): numbers below 2^32 mod BOUND are drawn again, so
 * none is more likely than another. */
__attribute__((visibility("default")))
u32 arc4random_uniform(u32 bound)
{
	u32 r, min;

	if (bound < 2)
		return 0;
	min = mod32(-bound, bound);
	do
		r = arc4random();
	while (r < min);
	return mod32(r, bound);
}
