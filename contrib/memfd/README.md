The memory glycin reads pictures into, for old kernels
======================================================

From Debian forky on, gdk-pixbuf, and so GTK 3, reads pictures with glycin: a
helper program reads the file and hands the picture over in a memfd, memory
with a file descriptor, which Linux has from 3.17 on (`memfd_create()`).
glycin has no other way. On an older kernel every picture failed ("Libc
error: ENOSYS"), the icons too. GTK 3 ends a program that cannot load even
its icon for a missing picture, so after `apt-forky-upgrade` on a Fire 7
(3.10) Xfce's panel ended as it started, and the session with it, about 12
seconds after the desktop was opened.

`libtrixie-memfd.so` does three things there, for glycin only:

- `memfd_create()` gives a file in `/dev/shm`, for the caller's user alone and
  taken out of its folder at once, so that it has no name and goes with the
  last descriptor of it, as a memfd does.
- `fcntl(F_ADD_SEALS)` on such a file says that it is sealed. No old kernel
  can seal one: the two sides are glycin's own programs, of one user, and
  neither changes the memory after it is sealed. `F_GET_SEALS`, with which a
  program asks whether it can trust memory it was given, and seals on any
  other file get the kernel's answer.
- `setrlimit64(RLIMIT_AS)` below 1 GB, in a process that is to become
  bubblewrap, sets 1 GB. glycin runs bubblewrap once to find out whether it
  can use it, with a limit worked out from `MemAvailable` in `/proc/meminfo`,
  which a kernel older than 3.14 does not say. The limit came out as nothing
  and the kernel killed bubblewrap as it started, which glycin does not take
  for a no, so it went on to use bubblewrap for every picture. Now bubblewrap
  says that the kernel has no namespaces for it, and glycin reads the
  pictures without it, as it does wherever bubblewrap does not work.

glycin is known by the names it gives its memfds, `glycin-frame` and
`seccomp-bpf-filter` (the filter it passes to bubblewrap). Every other program
gets the kernel's answer: they have ways of their own for an old kernel, which
they leave when `memfd_create()` works, and would then miss the seals.

The init component (`app/src/main/assets/env/include/init/deploy.sh`) lists
it in the container's `/etc/ld.so.preload` at every start when the kernel is
older than 3.17, and takes it out again on a newer kernel. glycin starts its
helper with an empty environment, so `LD_PRELOAD` would not reach that.

It is built without a C library (`-nostdlib`); the only thing it takes from
the program's C library is `dlsym()`, which glibc 2.34 and newer has in libc
itself.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-memfd.c`,
with the lists of what the library takes (`trixie-memfd.needs`) and gives
(`trixie-memfd.gives`). The app brings them to `/usr/local/src/trixie` in the
container at every start, and the library itself, built for both of its
architectures by `contrib/libs/build.sh` with Debian's cross
compilers. It puts it in `/usr/local/lib` at a start when the container's
was not built from the sources it brings (`trixie-memfd.built` beside them holds
the SHA-256 of them), so no device compiles it. `sudo trixie-lib-build memfd`
builds it by hand in a container, with Debian's gcc.
