/*
 * libtrixie-uname.so: uname() for a 32-bit ARM container on a 64-bit kernel.
 *
 * A 64-bit ARM kernel says its machine is "aarch64", or "armv8l" to a
 * program run with the 32-bit personality, even to a container whose
 * programs are all 32-bit (armhf). Programs that pick a binary by that
 * name then pick none, or a 64-bit one: Nextcloud's notify_push looks for
 * bin/armv8l/notify_push. This uname() asks the kernel and always answers
 * "armv7l" for the machine, whatever the kernel says: Debian's armhf
 * programs are built for ARMv7, so that is the name that picks theirs.
 *
 * It is listed in the container's /etc/ld.so.preload, so every program
 * that calls uname() through its C library gets this one. It uses no C
 * library itself (no DT_NEEDED), so the same file works with glibc and
 * with musl.
 */

struct utsname {
	char sysname[65];
	char nodename[65];
	char release[65];
	char version[65];
	char machine[65];
	char domainname[65];
};

static long sys_uname(struct utsname *u)
{
	register long r0 __asm__("r0") = (long)u;
	register long r7 __asm__("r7") = 122; /* __NR_uname, ARM EABI */
	__asm__ volatile("svc 0" : "+r"(r0) : "r"(r7) : "memory");
	return r0;
}

__attribute__((visibility("default")))
int uname(struct utsname *u)
{
	static const char armv7l[] = "armv7l";
	int i;

	if (sys_uname(u) != 0)
		return -1;
	for (i = 0; i < (int)sizeof(armv7l); i++)
		u->machine[i] = armv7l[i];
	return 0;
}
