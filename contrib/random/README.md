arc4random for kernels without getrandom
========================================

glibc 2.36 and newer have `arc4random()`, `arc4random_buf()` and
`arc4random_uniform()`, and take their randomness from the `getrandom()`
system call, which Linux has from 3.17 on. On an older kernel glibc opens
`/dev/urandom` instead, at each call. A program that has shut itself in a
sandbox before it asks cannot open the file, and glibc ends it with
"Fatal glibc error: cannot get entropy for arc4random".

OpenSSH 10's `sshd-auth`, the part of sshd that talks to a client before it
has logged in, does that: it calls `arc4random()` inside its seccomp
sandbox. On a device with a 3.10 or 3.14 kernel every SSH connection is
closed before the key exchange ("Connection closed by ... port 22" for the
client; sshd logs "child terminated by signal 31").

`libtrixie-random.so` gives programs these three functions, as OpenBSD's
`arc4random` works: a ChaCha20 key taken from the kernel as the library is
loaded, before the program runs and so before any sandbox, from which each
call makes its numbers, and then the next key (fast key erasure). In a new
process (after a fork) and after every 1.5 MB given, new randomness from the
kernel is mixed in when the process can still open `/dev/urandom`; a forked
process that cannot mixes in its process ID and the time, so parent and
child never give the same numbers.

The image has it, as `/usr/local/lib/libtrixie-random.so`; the init
component (`app/src/main/assets/env/include/init/deploy.sh`) lists it in the
container's `/etc/ld.so.preload` at every start when the kernel is older
than 3.17, and takes it out again on a newer kernel, where glibc's own
functions work.

It is built without a C library (`-nostdlib`, its own system calls, those
Linux 3.10 has), so it needs nothing and takes nothing from the program's C
library. Programs that call `getrandom()` or `getentropy()` themselves
still get the kernel's answer; on armhf `libgetentropy_shim.so` gives the
latter (`contrib/getentropy`).

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-random.c`,
with the lists of what the library takes (`trixie-random.needs`, nothing)
and gives (`trixie-random.gives`). The app brings them to
`/usr/local/src/trixie` in the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/libs/build.sh` with Debian's cross compilers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`trixie-random.built` beside them holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build random` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`.
