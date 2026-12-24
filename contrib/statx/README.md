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
the file's device number. It keeps the last table it read, and reads it
again only for a device the table lacks or in another mount namespace: the X
server asks thousands of times as it starts. Every other call gets the C library's answer
unchanged. The image has it, as `/usr/local/lib/libtrixie-statx.so`; the
init component (`app/src/main/assets/env/include/init/deploy.sh`) lists it
in the container's `/etc/ld.so.preload` at every start when the kernel is
older than 5.8, and takes it out again on a newer kernel.

It is built without a C library (`-nostdlib`, its own system calls), so it
needs no other library; the only thing it takes from the program's C
library is `dlsym()`, to find the real `statx()`, which glibc 2.34 and newer
has in libc itself.

Static programs and programs that make the system call themselves (Go
programs) still get the kernel's answer; none of systemd's does.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-statx.c`,
with the lists of what the library takes (`trixie-statx.needs`) and gives
(`trixie-statx.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/libs/build.sh` with Debian's cross compilers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`trixie-statx.built` beside them holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build statx` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`. It builds it
with Debian's gcc, checks that it links no library and takes and gives
what the lists say, and installs it in `/usr/local/lib` (gcc is installed
for the build and removed again, unless `--keep`).
