uname for 32-bit containers
===========================

A 64-bit ARM kernel names its machine `aarch64`, or `armv8l` to a program
run with the 32-bit personality, as the app runs a 32-bit container. Inside
an armhf container that name is misleading: every program there is 32-bit.
Programs that choose a binary by it choose a 64-bit one or none. Nextcloud's
notify_push makes `bin/armv8l/notify_push` executable, which does not
exist, and leaves `bin/armv7/notify_push`, the one NextcloudPi's service
runs, without its execute bit, so the service fails with "permission
denied".

`libtrixie-uname.so` gives programs a `uname()` that asks the kernel and
always answers `armv7l` for the machine, whatever the kernel says
(`aarch64`, `armv8l`, or another 32-bit name such as `armv6l`): Debian's
armhf programs are built for ARMv7, so `armv7l` is the name that picks
theirs. The armhf image has it, as `/usr/local/lib/libtrixie-uname.so`,
and the init component (`app/src/main/assets/env/include/init/deploy.sh`)
lists it in the container's `/etc/ld.so.preload` at every start, so every program that calls
`uname()` through its C library gets it: `uname -m`, PHP's `php_uname()`,
Python's `platform.machine()`. An arm64 container gets neither.

It is built without a C library (`-nostdlib`, the system call made
directly), so it needs nothing and works with glibc and with musl alike.

Programs that make the system call themselves still see the kernel's name:
static programs and Go programs, as the container's initd and the app's
curl, which do not choose anything by it. `/proc/cpuinfo` still says
`CPU architecture: 8`.

Its source is `app/src/main/assets/env/include/init/files/common/usr/local/src/trixie/trixie-uname.c`,
with the lists of what the library takes (`trixie-uname.needs`) and gives
(`trixie-uname.gives`). The app brings them to `/usr/local/src/trixie` in
the container at every start. The app brings the library
itself too, built for both of its architectures by
`contrib/image/tools/build-libs.sh` in Debian trixie containers, and puts
it in `/usr/local/lib` at a start when the container's was not built from
the sources it brings (`libtrixie-uname.so.source` holds the SHA-256 of
them), so no device compiles it. `sudo trixie-lib-build uname` builds it
by hand in a container, with Debian's gcc: it checks that it links no
library and takes and gives what the lists say, installs it in
`/usr/local/lib` with its stamp, and removes gcc again, unless `--keep`. It builds it
with Debian's gcc, checks that it links no library and takes and gives
what the lists say, and installs it in `/usr/local/lib` (gcc is installed
for the build and removed again, unless `--keep`).
