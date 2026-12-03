/*
 * What BusyBox needs from the C library that bionic's headers for Android
 * 5.0 (API 21) do not give it. contrib/busybox/build.sh includes this in
 * every file it compiles.
 *
 * BusyBox is linked statically, with the NDK's libc.a, which has every
 * function of current bionic: the functions declared here are in it; the
 * API 21 headers only leave them out. What bionic has not at all
 * (addmntent, ether_hostton, sigisemptyset, the CBQ definitions that
 * Linux 6.3 dropped from its headers) is defined here.
 */
#ifndef TRIXIE_ANDROID_COMPAT_H
#define TRIXIE_ANDROID_COMPAT_H
/* C only: build.sh includes it in BusyBox's assembly files too. */
#ifndef __ASSEMBLER__

#include <sys/types.h>
#include <limits.h>
#include <signal.h>
#include <stdio.h>
#include <string.h>
#include <time.h>
#include <glob.h>
#include <mntent.h>
#include <sys/swap.h>
#include <linux/types.h>

/* BusyBox is linked statically, with all of bionic: it then uses bionic's
 * getsid, sethostname, adjtimex and strchrnul, not its own
 * (patches/0002-static-bionic-libc.patch). */
#define BB_STATIC_BIONIC 1

/* In libc.a, newer than API 21's headers. */
char *strchrnul(const char *s, int c);
struct timex;
int adjtimex(struct timex *buf);
int sethostname(const char *name, size_t n);
int sigtimedwait(const sigset_t *set, siginfo_t *info, const struct timespec *timeout);
int getlogin_r(char *buffer, size_t size);
int glob(const char *pattern, int flags,
	int (*error_callback)(const char *path, int error), glob_t *result);
void globfree(glob_t *result);
char *hasmntopt(const struct mntent *entry, const char *option);
/* DNS message parsing (API 22), for nslookup. Included first, so that on
 * 32-bit ARM the header's renaming to __ns_* applies here too. */
#include <arpa/nameser.h>
uint16_t ns_get16(const u_char *src);
uint32_t ns_get32(const u_char *src);
int ns_initparse(const u_char *msg, int msg_size, ns_msg *handle);
int ns_parserr(ns_msg *handle, ns_sect section, int rr_number, ns_rr *rr);
int ns_name_uncompress(const u_char *msg, const u_char *eom, const u_char *src,
	char *dst, size_t dst_size);

/* Renaming a file. Current bionic does it with renameat2(), which Linux has
 * from 3.15: on an older kernel (Android 5 and 6 devices run 3.4 to 3.14)
 * every rename ended with "Function not implemented", so mv, sed -i and
 * whatever else writes a file and moves it into place did nothing. Ask the
 * kernel for renameat(), which every kernel these two architectures run
 * has. */
#include <fcntl.h>
#include <unistd.h>
#include <sys/syscall.h>
static inline int trixie_renameat(int old_dir, const char *old_path,
	int new_dir, const char *new_path)
{
	return syscall(__NR_renameat, old_dir, old_path, new_dir, new_path);
}
static inline int trixie_rename(const char *old_path, const char *new_path)
{
	return trixie_renameat(AT_FDCWD, old_path, AT_FDCWD, new_path);
}
#define renameat trixie_renameat
#define rename trixie_rename

/* glibc's; hush uses it. */
static inline int sigisemptyset(const sigset_t *set)
{
	sigset_t empty;
	sigemptyset(&empty);
	return memcmp(set, &empty, sizeof(empty)) == 0;
}

/* glibc's <sys/param.h> bit macros; the minix tools use them. */
#ifndef setbit
#define setbit(a, i) ((a)[(i) / CHAR_BIT] |= 1 << ((i) % CHAR_BIT))
#define clrbit(a, i) ((a)[(i) / CHAR_BIT] &= ~(1 << ((i) % CHAR_BIT)))
#endif

/* Appends ENTRY to an fstab-format file, as glibc's does (mount -w writes
 * /etc/mtab with it). Spaces and tabs in fields are written as octal. */
static inline void trixie_mntent_field(FILE *f, const char *s)
{
	for (; *s; s++) {
		if (*s == ' ' || *s == '\t' || *s == '\n' || *s == '\\')
			fprintf(f, "\\%03o", (unsigned char)*s);
		else
			fputc(*s, f);
	}
}
static inline int addmntent(FILE *f, const struct mntent *e)
{
	if (fseek(f, 0, SEEK_END) < 0)
		return 1;
	trixie_mntent_field(f, e->mnt_fsname); fputc(' ', f);
	trixie_mntent_field(f, e->mnt_dir); fputc(' ', f);
	trixie_mntent_field(f, e->mnt_type); fputc(' ', f);
	trixie_mntent_field(f, e->mnt_opts);
	fprintf(f, " %d %d\n", e->mnt_freq, e->mnt_passno);
	return ferror(f) != 0;
}

/* No /etc/ethers on Android: ether-wake takes MAC addresses only. */
struct ether_addr;
static inline int ether_hostton(const char *host, struct ether_addr *addr)
{
	(void)host; (void)addr;
	return -1;
}

/* The CBQ queueing discipline, which Linux 6.3 removed from its headers;
 * tc still prints its settings. From linux/pkt_sched.h of Linux 6.2. */
#define TC_CBQ_MAXPRIO		8
#define TC_CBQ_MAXLEVEL		8
#define TC_CBQ_DEF_EWMA		5
struct tc_cbq_lssopt {
	unsigned char change;
	unsigned char flags;
#define TCF_CBQ_LSS_BOUNDED	1
#define TCF_CBQ_LSS_ISOLATED	2
	unsigned char ewma_log;
	unsigned char level;
#define TCF_CBQ_LSS_FLAGS	1
#define TCF_CBQ_LSS_EWMA	2
#define TCF_CBQ_LSS_MAXIDLE	4
#define TCF_CBQ_LSS_MINIDLE	8
#define TCF_CBQ_LSS_OFFTIME	0x10
#define TCF_CBQ_LSS_AVPKT	0x20
	__u32 maxidle;
	__u32 minidle;
	__u32 offtime;
	__u32 avpkt;
};
struct tc_cbq_wrropt {
	unsigned char flags;
	unsigned char priority;
	unsigned char cpriority;
	unsigned char __reserved;
	__u32 allot;
	__u32 weight;
};
struct tc_cbq_ovl {
	unsigned char strategy;
#define TC_CBQ_OVL_CLASSIC	0
#define TC_CBQ_OVL_DELAY	1
#define TC_CBQ_OVL_LOWPRIO	2
#define TC_CBQ_OVL_DROP		3
#define TC_CBQ_OVL_RCLASSIC	4
	unsigned char priority2;
	__u16 pad;
	__u32 penalty;
};
struct tc_cbq_police {
	unsigned char police;
	unsigned char __res1;
	unsigned short __res2;
};
struct tc_cbq_fopt {
	__u32 split;
	__u32 defmap;
	__u32 defchange;
};
struct tc_cbq_xstats {
	__u32 borrows;
	__u32 overactions;
	__s32 avgidle;
	__s32 undertime;
};
enum {
	TCA_CBQ_UNSPEC,
	TCA_CBQ_LSSOPT,
	TCA_CBQ_WRROPT,
	TCA_CBQ_FOPT,
	TCA_CBQ_OVL_STRATEGY,
	TCA_CBQ_RATE,
	TCA_CBQ_RTAB,
	TCA_CBQ_POLICE,
	__TCA_CBQ_MAX,
};
#define TCA_CBQ_MAX (__TCA_CBQ_MAX - 1)

#endif /* __ASSEMBLER__ */
#endif
