/*
 * trixie-lan: lets the container's programs use the local network on Android
 * 17 and newer.
 *
 * Android 17 drops what a program sends to the local network, and what it
 * gets from there, unless the program's uid has the permission
 * ACCESS_LOCAL_NETWORK. The container's uids are no apps of Android's and
 * cannot be given it: Pi-hole answered only on the phone itself, and the
 * desktop's browser did not reach the router. Android's filter is a BPF
 * program in the kernel which reads two tables (packages/modules/
 * Connectivity, bpf/progs/netd.c and netd.h):
 *
 *  - permission_propagation_enabled_map, one value: whether the permission
 *    counts. Off, the protection is off for the whole phone, but for apps
 *    Android lists as blocked. Android 17's second update (QPR2) no longer
 *    has it.
 *  - uid_permission_chunk_map: seven bits for each uid, the lowest of them
 *    ACCESS_LOCAL_NETWORK. Where the first table is gone, the uids below
 *    10000, which are Android's own and the container's, get that bit here;
 *    apps keep what the user gave them.
 *
 * Android sets both tables again when it starts, so this runs at each start
 * of the container, as root. A table that is not as known here is left alone.
 *
 * Exit status: 0 changed, 1 nothing to do (no such protection, or it is off
 * already), 2 could not be changed (the reason is on stderr).
 */
#include <errno.h>
#include <linux/bpf.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/syscall.h>
#include <unistd.h>

#define TABLES "/sys/fs/bpf/netd_shared/"
#define SWITCH TABLES "map_netd_permission_propagation_enabled_map"
#define UIDS TABLES "map_netd_uid_permission_chunk_map"

#define BITS 7			/* a uid's permissions */
#define PER_BLOCK (64 / BITS)	/* uids in a 64-bit block */
#define BLOCKS 128		/* blocks in a chunk, a table's entry */
#define PER_CHUNK (BLOCKS * PER_BLOCK)
#define LOCAL_NETWORK 1u
#define NO_INTERNET 4u
#define APPS 10000		/* the first uid of an app */

static int bpf(int cmd, union bpf_attr *attr)
{
	return (int)syscall(__NR_bpf, cmd, attr, sizeof(*attr));
}

static int failed(const char *what)
{
	fprintf(stderr, "%s: %s\n", what, strerror(errno));
	return 2;
}

/* Opens a table, and checks its kind and the sizes of its keys and values. */
static int table(const char *path, uint32_t type, uint32_t value)
{
	union bpf_attr attr;
	struct bpf_map_info info;
	int fd;

	memset(&attr, 0, sizeof(attr));
	attr.pathname = (uintptr_t)path;
	fd = bpf(BPF_OBJ_GET, &attr);
	if (fd < 0)
		return -1;
	memset(&attr, 0, sizeof(attr));
	memset(&info, 0, sizeof(info));
	attr.info.bpf_fd = (uint32_t)fd;
	attr.info.info_len = sizeof(info);
	attr.info.info = (uintptr_t)&info;
	if (bpf(BPF_OBJ_GET_INFO_BY_FD, &attr) < 0)
		return -1;
	if (info.type != type || info.key_size != 4 || info.value_size != value) {
		errno = EPROTO;
		return -1;
	}
	return fd;
}

static int entry(int cmd, int fd, uint32_t key, void *value)
{
	union bpf_attr attr;

	memset(&attr, 0, sizeof(attr));
	attr.map_fd = (uint32_t)fd;
	attr.key = (uintptr_t)&key;
	attr.value = (uintptr_t)value;
	return bpf(cmd, &attr);
}

static int switch_off(void)
{
	uint8_t on;
	int fd = table(SWITCH, BPF_MAP_TYPE_ARRAY, sizeof(on));

	if (fd < 0 || entry(BPF_MAP_LOOKUP_ELEM, fd, 0, &on) < 0)
		return failed(SWITCH);
	if (!on)
		return 1;
	on = 0;
	if (entry(BPF_MAP_UPDATE_ELEM, fd, 0, &on) < 0)
		return failed(SWITCH);
	return 0;
}

static int allow_uids(void)
{
	uint64_t chunk[BLOCKS];
	uint32_t uid, id;
	int changed = 0;
	int fd = table(UIDS, BPF_MAP_TYPE_HASH, sizeof(chunk));

	if (fd < 0)
		return failed(UIDS);
	/* root always has the local network and the internet: if its entry does
	 * not say so, the bits mean something else */
	if (entry(BPF_MAP_LOOKUP_ELEM, fd, 0, chunk) < 0)
		return failed(UIDS);
	if ((chunk[0] & (LOCAL_NETWORK | NO_INTERNET)) != LOCAL_NETWORK) {
		errno = EPROTO;
		return failed(UIDS);
	}
	for (id = 0; id * PER_CHUNK < APPS; id++) {
		int new = 0;

		/* a chunk that is missing is one with no bit set */
		if (entry(BPF_MAP_LOOKUP_ELEM, fd, id, chunk) < 0) {
			if (errno != ENOENT)
				return failed(UIDS);
			memset(chunk, 0, sizeof(chunk));
		}
		for (uid = id * PER_CHUNK; uid < (id + 1) * PER_CHUNK && uid < APPS; uid++) {
			uint64_t bit = (uint64_t)LOCAL_NETWORK << (uid % PER_BLOCK * BITS);
			uint64_t *block = &chunk[uid / PER_BLOCK % BLOCKS];

			if (!(*block & bit)) {
				*block |= bit;
				new = 1;
			}
		}
		if (!new)
			continue;
		if (entry(BPF_MAP_UPDATE_ELEM, fd, id, chunk) < 0)
			return failed(UIDS);
		changed = 1;
	}
	return changed ? 0 : 1;
}

int main(int argc, char **argv)
{
	/* "uids": as where the switch is gone, to try that on a phone that has it */
	int uids = argc > 1 && strcmp(argv[1], "uids") == 0;

	if (!uids && access(SWITCH, F_OK) == 0)
		return switch_off();
	if (access(UIDS, F_OK) == 0)
		return allow_uids();
	return 1;
}
