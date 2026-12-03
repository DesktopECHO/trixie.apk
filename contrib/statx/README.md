statx with the mount ID for old kernels
=======================================

Debian forky's systemd (262 and newer) needs the mount ID that `statx()`
returns from Linux 5.8 on (`STATX_MNT_ID`). Its programs look a path up one
directory at a time and compare mount IDs on the way; on an older kernel
they stop with "Protocol driver not attached". That stops
`systemd-machine-id-setup` in systemd's own setup, and `systemd-sysusers`
and `systemd-tmpfiles`, which many packages run as they are installed
(cron, D-Bus, OpenSSH, Avahi, polkit and others), so an upgrade to forky
cannot finish. Android devices run older kernels: the ones Trixie is tried
on have 3.10 to 5.4.

`libtrixie-statx.so` gives programs a `statx()` that calls the C library's
and, when the caller asked for the mount ID and the kernel left it out,
finds it as systemd did before 262: from `/proc/self/fdinfo` (Linux 3.15),
then `name_to_handle_at()`, then the mount in `/proc/self/mountinfo` with
the file's device number. Every other call gets the C library's answer
unchanged. The init component
(`app/src/main/assets/env/include/init/deploy.sh`) puts it in the
container at every start when the kernel is older than 5.8, as
`/usr/local/lib/libtrixie-statx.so`, and lists it in the container's
`/etc/ld.so.preload`; on a newer kernel it takes both out again.

It is built without a C library (`-nostdlib`, its own system calls), so it
needs no other library; the only thing it takes from the program's C
library is `dlsym()`, to find the real `statx()`, which glibc 2.34 and newer
has in libc itself:

    contrib/statx/build.sh /path/to/android-ndk-r28c

`build.sh` uses the NDK's clang, builds it for armv7 and arm64, checks that
it needs nothing but `dlsym()`, and puts it in
`app/src/main/assets/env/include/init/files/{armv7,arm64}/usr/local/lib`.

Static programs and programs that make the system call themselves (Go
programs) still get the kernel's answer; none of systemd's does.
