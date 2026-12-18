getentropy for kernels without getrandom
========================================

glibc's `getentropy()` asks the `getrandom()` system call, which Linux has
from 3.17 on, and has no other way. On a device with a 3.10 or 3.14 kernel
it fails with "Function not implemented".

`libgetentropy_shim.so` gives programs a `getentropy()` that asks
`getrandom()` too, and reads `/dev/urandom` where the kernel has no such
call. In everything else it answers as glibc's does: all the bytes or a
failure, and at most 256 of them.

The armhf image has it, as `/usr/local/lib/libgetentropy_shim.so` and the
first line of `/etc/ld.so.preload` (`contrib/image/tools/to-initd.sh`), so
every program loads it. `arc4random()`, which glibc takes from the same
system call, is `libtrixie-random.so`'s (`contrib/random`).

    contrib/getentropy/build.sh

builds it from `getentropy_shim.c` with Debian's `gcc-arm-linux-gnueabihf`
(the script says how to run it in a container on another system), into
`contrib/image/armhf/usr/local/lib`, where the image tool takes it from. It
links no C library and makes its own system calls, those Linux 3.10 has; the
script checks that it gives `getentropy()` and takes only
`__errno_location()`.
