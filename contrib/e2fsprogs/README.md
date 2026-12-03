e2fsprogs in Trixie.apk
=======================

Trixie.apk's `mke2fs` and `e2fsck` (`files/bin`), which make and check the
file system of a container kept in an image file or a partition, are built
from source by `build.sh`: e2fsprogs 1.47.4, static programs for Android 5.0
(API 21) and newer, for armeabi-v7a and arm64-v8a.

    contrib/e2fsprogs/build.sh /path/to/android-ndk-r28c [work folder]

It downloads e2fsprogs, checks it against the SHA-256 kernel.org publishes,
applies `patches/`, builds the two programs and puts them in
`app/src/main/assets/bin/arm` and `arm_64`.

File systems the phone can mount
--------------------------------

The file system is mounted by the phone's own kernel, which on Android 5 is
Linux 3.4 or 3.10. e2fsprogs 1.47's ext4 has features those kernels refuse:
`metadata_csum` (Linux 3.18), `metadata_csum_seed` (4.4) and `orphan_file`
(5.15). `0001-ext4-features-for-linux-3.patch` leaves them out of the
built-in settings, so an ext4 made by Trixie.apk mounts on every kernel
Android 5 and newer runs. ext2, which is the default, and ext3 are as
e2fsprogs makes them.

The programs look for `mke2fs.conf` and `e2fsck.conf` in the app's
`files/etc`, where there are none, so they use their built-in settings.
Android's own `/etc/mke2fs.conf` is for Android's partitions and is not
read.

Android
-------

The programs are linked with the NDK's `libc.a`, which is all of current
bionic, whatever the API level; bionic's headers for API 21 only declare
less of it. `build.sh` tells configure that the functions added after API 21
are not there (e2fsprogs does without them: for random numbers it reads
`/dev/urandom`), except `hasmntopt`, which `compat/android-compat.h`
declares.

`e2fsck` finds out whether a file system is mounted from `/proc/mounts`, and
refuses to check one that is. Because the programs carry current bionic, not
the phone's, they do not depend on the phone's C library. They run on
Android 11 and 14 (moto e20, Nord N200); older ones could not be tried.
