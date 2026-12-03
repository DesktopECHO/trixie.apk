/*
 * System V shared memory for programs on a kernel without it.
 *
 * Android's kernels are built without System V IPC, so shmget() fails with
 * ENOSYS. X's MIT-SHM extension rests on it: a program puts an image in a
 * segment and the X server reads it from there. Without it every image goes
 * through the X socket, copied into the kernel and out again, in memory
 * that is new for every frame: for a full-screen video in Chromium that is
 * about 10 MB a frame, and most of the compositor's time.
 *
 * Preloaded into every program (/etc/ld.so.preload), this gives shmget(),
 * shmat(), shmdt() and shmctl() on top of files in /dev/shm, a tmpfs that
 * every program in the container reaches: segment ID is the file
 * /dev/shm/sysv-shm.ID, and shmat() maps it, so two programs that attach the
 * same ID share the same memory, as with the kernel's. On a kernel that has
 * System V shared memory, the calls go to it unchanged. TRIXIE_SHM_EMULATE=1
 * in the environment uses the files there too, for tests.
 *
 * A private segment (IPC_PRIVATE) gets ID (creator's pid << 8 | n). Its
 * removal (IPC_RMID) takes effect when its creator detaches it, as a program
 * may mark a segment for removal before it passes the ID on: Chromium does,
 * and the X server attaches only then. The files of creators that have ended
 * are removed by the next shmget() of a private segment, in any program, at
 * most every ten seconds. A keyed segment gets ID (1 << 30 | the key's low
 * 30 bits) and is removed at IPC_RMID.
 *
 * What it does not do: shm_nattch counts only this process's attachments
 * (at least 1), ipcs lists nothing (IPC_INFO, SHM_INFO), and SHM_HUGETLB,
 * SHM_NORESERVE and SHM_REMAP are ignored.
 */
#define _GNU_SOURCE
#include <dirent.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <pthread.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/shm.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define DIR_PATH "/dev/shm"
#define PREFIX "sysv-shm."
#define KEYED (1 << 30)
#define COLLECT_SECONDS 10

static int (*real_shmget)(key_t, size_t, int);
static void *(*real_shmat)(int, const void *, int);
static int (*real_shmdt)(const void *);
static int (*real_shmctl)(int, int, struct shmid_ds *);

static pthread_once_t once = PTHREAD_ONCE_INIT;
static int emulate;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static unsigned counter;
static time_t collected_at;
static int collected;

/* This process's attachments, and the segments it created and has marked
 * for removal; both grow as needed. */
struct attachment {
	void *addr;
	size_t size;
	int id;
};
static struct attachment *attached;
static size_t num_attached, max_attached;
static int *removed;
static size_t num_removed, max_removed;

static void init(void)
{
	const char *force;
	int saved = errno;

	real_shmget = dlsym(RTLD_NEXT, "shmget");
	real_shmat = dlsym(RTLD_NEXT, "shmat");
	real_shmdt = dlsym(RTLD_NEXT, "shmdt");
	real_shmctl = dlsym(RTLD_NEXT, "shmctl");
	force = secure_getenv("TRIXIE_SHM_EMULATE");
	if (force != NULL && strcmp(force, "1") == 0) {
		emulate = 1;
	} else {
		int id = real_shmget(IPC_PRIVATE, 4096, IPC_CREAT | 0600);
		if (id >= 0)
			real_shmctl(id, IPC_RMID, NULL);
		else
			emulate = errno == ENOSYS;
	}
	errno = saved;
}

static void path_of(int id, char *path, size_t len)
{
	snprintf(path, len, DIR_PATH "/" PREFIX "%d", id);
}

static int is_private(int id)
{
	return id > 0 && !(id & KEYED);
}

/* Removes the files of private segments whose creator has ended. Called
 * with the lock held. */
static void collect(void)
{
	struct timespec now;
	DIR *dir;
	struct dirent *entry;

	clock_gettime(CLOCK_MONOTONIC, &now);
	if (collected && now.tv_sec - collected_at < COLLECT_SECONDS)
		return;
	collected = 1;
	collected_at = now.tv_sec;
	dir = opendir(DIR_PATH);
	if (dir == NULL)
		return;
	while ((entry = readdir(dir)) != NULL) {
		char *end;
		long id;
		if (strncmp(entry->d_name, PREFIX, sizeof(PREFIX) - 1) != 0)
			continue;
		id = strtol(entry->d_name + sizeof(PREFIX) - 1, &end, 10);
		if (*end != '\0' || id <= 0 || id > 0x7fffffff || !is_private((int)id))
			continue;
		if (kill((pid_t)(id >> 8), 0) < 0 && errno == ESRCH)
			unlinkat(dirfd(dir), entry->d_name, 0);
	}
	closedir(dir);
}

/* The segment's file, opened without following a link; -1 with errno. */
static int open_segment(const char *path, int flags, mode_t mode)
{
	int fd = open(path, flags | O_NOFOLLOW | O_CLOEXEC, mode);
	struct stat st;

	if (fd < 0)
		return -1;
	if (fstat(fd, &st) < 0 || !S_ISREG(st.st_mode)) {
		close(fd);
		errno = EINVAL;
		return -1;
	}
	return fd;
}

int shmget(key_t key, size_t size, int flags)
{
	char path[64];
	int fd = -1, id = 0, created = 0;
	int open_flags = O_RDWR;
	mode_t mode = flags & 0777;
	struct stat st;

	pthread_once(&once, init);
	if (!emulate)
		return real_shmget(key, size, flags);

	if (key == IPC_PRIVATE) {
		if (size == 0) {
			errno = EINVAL;
			return -1;
		}
		pthread_mutex_lock(&lock);
		collect();
		for (int tries = 0; tries < 256; tries++) {
			id = (int)(((unsigned)getpid() & 0x3fffff) << 8 | (counter++ & 0xff));
			if (id == 0)
				continue;
			path_of(id, path, sizeof(path));
			fd = open_segment(path, open_flags | O_CREAT | O_EXCL, mode);
			if (fd >= 0 || errno != EEXIST)
				break;
		}
		pthread_mutex_unlock(&lock);
		created = fd >= 0;
	} else {
		id = KEYED | ((int)key & (KEYED - 1));
		path_of(id, path, sizeof(path));
		/* read-only: finding it needs no write access, shmat() asks for
		 * what it maps */
		fd = open_segment(path, O_RDONLY, 0);
		if (fd >= 0 && (flags & IPC_CREAT) && (flags & IPC_EXCL)) {
			close(fd);
			errno = EEXIST;
			return -1;
		}
		if (fd < 0 && errno == ENOENT && (flags & IPC_CREAT)) {
			if (size == 0) {
				errno = EINVAL;
				return -1;
			}
			fd = open_segment(path, open_flags | O_CREAT | O_EXCL, mode);
			created = fd >= 0;
			if (fd < 0 && errno == EEXIST && !(flags & IPC_EXCL))
				fd = open_segment(path, O_RDONLY, 0);
		}
	}
	if (fd < 0)
		return -1;
	if (fstat(fd, &st) < 0) {
		close(fd);
		return -1;
	}
	if (created) {
		fchmod(fd, mode);
		if (ftruncate(fd, (off_t)size) < 0) {
			int saved = errno;
			unlink(path);
			close(fd);
			errno = saved;
			return -1;
		}
	} else if ((size_t)st.st_size < size || st.st_size == 0) {
		/* too small, or a creator that has not set its size yet */
		close(fd);
		errno = EINVAL;
		return -1;
	}
	close(fd);
	return id;
}

/* Records an attachment; 0, or -1 when there is no memory for the record.
 * Called with the lock held. */
static int record(void *addr, size_t size, int id)
{
	if (num_attached == max_attached) {
		size_t want = max_attached ? max_attached * 2 : 64;
		struct attachment *grown = realloc(attached, want * sizeof(*attached));
		if (grown == NULL)
			return -1;
		attached = grown;
		max_attached = want;
	}
	attached[num_attached].addr = addr;
	attached[num_attached].size = size;
	attached[num_attached].id = id;
	num_attached++;
	return 0;
}

/* 1 when this process has the segment attached. Called with the lock held. */
static int attached_here(int id)
{
	for (size_t i = 0; i < num_attached; i++)
		if (attached[i].id == id)
			return 1;
	return 0;
}

void *shmat(int id, const void *addr, int flags)
{
	char path[64];
	struct stat st;
	int fd, prot = PROT_READ, mmap_flags = MAP_SHARED;
	void *p;

	pthread_once(&once, init);
	if (!emulate)
		return real_shmat(id, addr, flags);

	path_of(id, path, sizeof(path));
	fd = open_segment(path, (flags & SHM_RDONLY) ? O_RDONLY : O_RDWR, 0);
	if (fd < 0) {
		errno = errno == ENOENT ? EINVAL : errno;
		return (void *)-1;
	}
	if (fstat(fd, &st) < 0 || st.st_size == 0) {
		close(fd);
		errno = EINVAL;
		return (void *)-1;
	}
	if (!(flags & SHM_RDONLY))
		prot |= PROT_WRITE;
	if (flags & SHM_EXEC)
		prot |= PROT_EXEC;
	if (addr != NULL) {
		if (flags & SHM_RND)
			addr = (const void *)((unsigned long)addr & ~(unsigned long)(SHMLBA - 1));
		mmap_flags |= MAP_FIXED;
	}
	p = mmap((void *)addr, (size_t)st.st_size, prot, mmap_flags, fd, 0);
	close(fd);
	if (p == MAP_FAILED)
		return (void *)-1;

	pthread_mutex_lock(&lock);
	if (record(p, (size_t)st.st_size, id) < 0) {
		pthread_mutex_unlock(&lock);
		munmap(p, (size_t)st.st_size);
		errno = ENOMEM;
		return (void *)-1;
	}
	pthread_mutex_unlock(&lock);
	return p;
}

int shmdt(const void *addr)
{
	size_t size = 0;
	int id = 0, remove = 0;

	pthread_once(&once, init);
	if (!emulate)
		return real_shmdt(addr);

	pthread_mutex_lock(&lock);
	for (size_t i = 0; i < num_attached; i++) {
		if (attached[i].addr == addr) {
			size = attached[i].size;
			id = attached[i].id;
			attached[i] = attached[--num_attached];
			break;
		}
	}
	if (size != 0 && !attached_here(id)) {
		for (size_t i = 0; i < num_removed; i++) {
			if (removed[i] == id) {
				removed[i] = removed[--num_removed];
				remove = 1;
				break;
			}
		}
	}
	pthread_mutex_unlock(&lock);
	if (size == 0) {
		errno = EINVAL;
		return -1;
	}
	if (remove) {
		char path[64];
		path_of(id, path, sizeof(path));
		unlink(path);
	}
	return munmap((void *)addr, size);
}

int shmctl(int id, int cmd, struct shmid_ds *buf)
{
	char path[64];
	struct stat st;

	pthread_once(&once, init);
	if (!emulate)
		return real_shmctl(id, cmd, buf);

	path_of(id, path, sizeof(path));
	switch (cmd) {
	case IPC_STAT:
	case SHM_STAT:
	case SHM_STAT_ANY: {
		int nattch = 0;
		if (lstat(path, &st) < 0 || !S_ISREG(st.st_mode)) {
			errno = EINVAL;
			return -1;
		}
		pthread_mutex_lock(&lock);
		for (size_t i = 0; i < num_attached; i++)
			if (attached[i].id == id)
				nattch++;
		pthread_mutex_unlock(&lock);
		memset(buf, 0, sizeof(*buf));
		buf->shm_perm.__key = (id & KEYED) ? (key_t)(id & (KEYED - 1)) : IPC_PRIVATE;
		buf->shm_perm.uid = buf->shm_perm.cuid = st.st_uid;
		buf->shm_perm.gid = buf->shm_perm.cgid = st.st_gid;
		buf->shm_perm.mode = st.st_mode & 0777;
		buf->shm_segsz = (size_t)st.st_size;
		buf->shm_cpid = is_private(id) ? (pid_t)(id >> 8) : 0;
		buf->shm_nattch = nattch ? nattch : 1;
		buf->shm_ctime = st.st_ctime;
		buf->shm_atime = buf->shm_dtime = st.st_atime;
		return cmd == IPC_STAT ? 0 : id;
	}
	case IPC_SET: {
		int fd = open_segment(path, O_RDONLY, 0);
		if (fd < 0) {
			errno = errno == ENOENT ? EINVAL : errno;
			return -1;
		}
		if (fchmod(fd, buf->shm_perm.mode & 0777) < 0 ||
		    (fchown(fd, buf->shm_perm.uid, buf->shm_perm.gid) < 0 && errno != EPERM)) {
			int saved = errno;
			close(fd);
			errno = saved;
			return -1;
		}
		close(fd);
		return 0;
	}
	case IPC_RMID: {
		int mine = 0;
		if (lstat(path, &st) < 0 || !S_ISREG(st.st_mode)) {
			errno = EINVAL;
			return -1;
		}
		if (is_private(id) && (pid_t)(id >> 8) == (getpid() & 0x3fffff)) {
			pthread_mutex_lock(&lock);
			mine = attached_here(id);
			if (mine) {
				int known = 0;
				for (size_t i = 0; i < num_removed; i++)
					if (removed[i] == id)
						known = 1;
				if (!known && num_removed == max_removed) {
					size_t want = max_removed ? max_removed * 2 : 64;
					int *grown = realloc(removed, want * sizeof(*removed));
					if (grown == NULL)
						mine = 0; /* remove the file now: no record */
					else {
						removed = grown;
						max_removed = want;
					}
				}
				if (mine && !known)
					removed[num_removed++] = id;
			}
			pthread_mutex_unlock(&lock);
		}
		/* Not attached here: nobody this process knows of needs the file. */
		if (!mine)
			unlink(path);
		return 0;
	}
	case SHM_LOCK:
	case SHM_UNLOCK:
		return 0;
	default:
		errno = EINVAL;
		return -1;
	}
}
