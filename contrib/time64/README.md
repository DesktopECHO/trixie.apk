Waits with no end on kernels before 5.1
=======================================

Debian's armhf programs are built with a 64-bit `time_t`. glibc waits on a
futex with the kernel's `futex_time64` call, which Linux has from 5.1 on. On
an older kernel it falls back to the 32-bit call, and there a deadline that
does not fit in 32 bits (after January 2038 on the clock of the day, more
than 68 years ahead on the monotonic one) makes the wait fail at once with
`EOVERFLOW` instead of waiting. Programs that mean "wait until it happens"
give such a deadline. Mesa's Vulkan window code waits for its next image
with one: on a moto e20 (Linux 4.14) every Vulkan window gave up before its
first picture ("out of date") and was made again, over and over, so it
stayed black.

`libtrixie-time64.so` gives glibc's waits with a deadline
(`pthread_cond_timedwait()` and `pthread_cond_clockwait()`, the mutex, rwlock
and join ones, `sem_timedwait()`, `sem_clockwait()`, C11's `cnd_timedwait()`
and `mtx_timedlock()`, each as the 64-bit-time symbol programs call) a
deadline that does not fit as the latest one that does, 2^31 - 1 seconds:
still a wait with no end for the program, and one the 32-bit call accepts. A
deadline that fits is passed on as it is. The armhf image has it, as
`/usr/local/lib/libtrixie-time64.so`, and the init component
(`app/src/main/assets/env/include/init/deploy.sh`) lists it in the
container's `/etc/ld.so.preload` at every start in a 32-bit container on a
kernel older than 5.1. An arm64 container, and a newer kernel, get neither.

It links no C library: the glibc functions it passes the calls on to it
finds with `dlsym()`.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-time64.c`,
with the lists of what the library takes (`trixie-time64.needs`) and gives
(`trixie-time64.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/image/tools/build-libs.sh` in Debian trixie containers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`libtrixie-time64.so.source` holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build time64` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`.
