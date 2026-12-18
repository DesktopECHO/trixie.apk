pidfds for old kernels
======================

Debian forky's systemd (258 and newer) needs pidfds, file descriptors that
stand for a process, which Linux has from 5.3 on (`pidfd_open()`). On an
older kernel `pam_systemd` stops with "Failed to acquire PID reference on
ourselves: Function not implemented" and logind makes no session, so
`su -l`, SSH and the desktop get no `XDG_SESSION_ID` and `loginctl` lists
nothing. It also knows a process's control group only from the cgroup v2
line of `/proc/PID/cgroup` (`0::PATH`), which a kernel before 4.5 does not
write: there journald exits with "Failed to acquire cgroup root path" and
logind cannot tell which session a process is in. Android devices run older
kernels: the ones Trixie is tried on have 3.10 to 5.4.

`libtrixie-pidfd.so` gives systemd's code what it needs on such a kernel:

- `pidfd_open()` (also through `syscall()`) returns the read end of a pipe
  for the process. A thread looks at the process four times a second and,
  once it has ended, writes a byte, so the read end becomes readable as a
  pidfd would. `pidfd_send_signal()`, `waitid(P_PIDFD)` and the "Pid:" line
  of `/proc/self/fdinfo/FD` work on it. That line is there for `fopen()`,
  with which systemd 258 and newer reads it, and for `openat()`, with which
  trixie's systemd, 257, does; 257 takes it only from a regular file, so it
  gets one with no name in `/run/trixie-pidfd` (`/dev/shm` for a program
  that is not root's). Without the line logind takes the pipe for no pidfd
  and refuses the login's session: "Failed to create session: Inappropriate
  ioctl for device". A pipe made by root's process is
  noted in `/run/trixie-pidfd`, so the process it is passed to (logind,
  given `pam_systemd`'s over D-Bus) knows it too.
- `/proc/PID/cgroup`, read by systemd's code, gets a `0::PATH` line from the
  older hierarchy named "systemd" (`/sys/fs/cgroup/systemd`), which
  `trixie-journal-setup` mounts on a kernel without cgroup v2 and where
  `android-systemd-dbus` makes the sessions' scopes.

Only calls from systemd's own code (a file with "systemd" in its name) are
answered; other programs keep the kernel's answer and their own fallbacks.
On a kernel with `pidfd_open()` it only passes calls on, but for one.

Android's kernels from 4.9 to 4.19 have `pidfd_open()`, Android's own
backport, without `waitid(P_PIDFD)`, which Linux has from 5.4 on. GLib
watches every child through a pidfd when `pidfd_open()` works, and its
`waitid(P_PIDFD)` then fails with `EINVAL` ("waitid(pid:N, pidfd=M) failed:
Invalid argument" in `~/.xsession-errors`): the child's status is never
taken and it stays a zombie, so the desktop session, the settings daemon
and GVfs each leave one for every program they ran, over a hundred in twenty
minutes on a moto e20. So for any caller, a `waitid(P_PIDFD)` that the
kernel refuses with `EINVAL` waits for the pidfd's process by its number
instead, read from the "Pid:" line of `/proc/self/fdinfo/FD`.

The image has it,
as `/usr/local/lib/libtrixie-pidfd.so`; the init component
(`app/src/main/assets/env/include/init/deploy.sh`) lists it in the
container's `/etc/ld.so.preload` at every start when the kernel is older
than 5.3, and takes it out again on a newer kernel.

It is built without a C library (`-nostdlib`, its own system calls, those
Linux 3.10 has); the only thing it takes from the program's C library is
`dlsym()`, which glibc 2.34 and newer has in libc itself.

A logind that restarts while the container runs loses the sessions it had:
it keeps their pidfds in systemd's file store, which initd does not have.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-pidfd.c`,
with the lists of what the library takes (`trixie-pidfd.needs`) and gives
(`trixie-pidfd.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/libs/build.sh` with Debian's cross compilers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`trixie-pidfd.built` beside them holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build pidfd` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`. It builds it
with Debian's gcc, checks that it links no library and takes and gives
what the lists say, and installs it in `/usr/local/lib` (gcc is installed
for the build and removed again, unless `--keep`).
