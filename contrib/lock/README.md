systemd's file locks for old kernels
====================================

systemd locks a file with an "open file description" lock
(`fcntl(F_OFD_SETLKW)`), which Linux has from 3.15 on. An older kernel does
not know the command and answers `EINVAL`, and systemd has no other way.
`systemd-sysusers` takes the lock of `/etc/passwd` (`/etc/.pwd.lock`) before
it looks whether a package's user is there, so there it stops with "Failed to
take /etc/passwd lock: Invalid argument". Packages run it as they are
installed: on a device with a 3.10 or 3.14 kernel every upgrade of `dbus` or
`openssh-server` failed and left the package half configured.

`libtrixie-lock.so` asks for a lock that the kernel refused that way again as
the lock every kernel has, the process's own (`F_SETLKW`, `F_SETLK`,
`F_GETLK`). The two kinds exclude each other, so the file is locked against
`useradd`, `passwd` and every other program as it was. They differ in what
ends them: a process's lock goes when the process closes any descriptor of
the file, and a child does not have it.

That is why only calls from systemd's own code (a file with "systemd" in its
name) are answered: it opens a lock's file once and holds it. Other programs
get the kernel's answer and keep their own fallbacks, which may rely on what
a process's lock does not do.

The init component (`app/src/main/assets/env/include/init/deploy.sh`) lists
it in the container's `/etc/ld.so.preload` at every start when the kernel is
older than 3.15, and takes it out again on a newer kernel.

It is built without a C library (`-nostdlib`); the only thing it takes from
the program's C library is `dlsym()`, which glibc 2.34 and newer has in libc
itself.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-lock.c`,
with the lists of what the library takes (`trixie-lock.needs`) and gives
(`trixie-lock.gives`). The app brings them to `/usr/local/src/trixie` in the
container at every start, and the library itself, built for both of its
architectures by `contrib/image/tools/build-libs.sh` in Debian trixie
containers. It puts it in `/usr/local/lib` at a start when the container's
was not built from the sources it brings (`libtrixie-lock.so.source` holds
the SHA-256 of them), so no device compiles it. `sudo trixie-lib-build lock`
builds it by hand in a container, with Debian's gcc.
