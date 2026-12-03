/*
 * Included in every file of Trixie.apk's e2fsprogs build (build.sh).
 *
 * The programs are linked with the NDK's libc.a, which is all of current
 * bionic; its headers for API 21 leave out what came later. This declares
 * what e2fsprogs uses of that.
 */
#ifndef TRIXIE_ANDROID_COMPAT_H
#define TRIXIE_ANDROID_COMPAT_H
#ifndef __ASSEMBLER__

struct mntent;
/* <mntent.h>, API 26 */
char *hasmntopt(const struct mntent *, const char *);

#endif
#endif
