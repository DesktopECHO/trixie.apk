BusyBox in Trixie.apk
=====================

Trixie.apk's BusyBox (`files/bin/busybox`, which `cli.sh` and the app's
scripts run on the Android side) is built from source by `build.sh`: BusyBox
1.38.0, one static program for Android 5.0 (API 21) and newer, for
armeabi-v7a and arm64-v8a.

    contrib/busybox/build.sh /path/to/android-ndk-r28c [work folder]

It downloads BusyBox, checks it against the SHA-256 busybox.net publishes,
applies `patches/`, builds with `busybox.config` and puts the programs in
`app/src/main/assets/bin/arm/busybox` and `arm_64/busybox`.

The configuration
-----------------

`busybox.config` has the applets and options of the BusyBox Trixie.apk had
before, Linux Deploy's 1.34.1 build (378 applets), with these changes:

- On: `tar`, `unzip` and `cpio` refuse to write outside the folder they
  extract to (`FEATURE_PATH_TRAVERSAL_PROTECTION`); `find` takes `-atime`,
  `-ctime`, `-amin`, `-cmin`, `-samefile` and `-ok`; `--version`; time zones
  in `date`; the applets `lsblk`, `vmstat`, `tree`, `uuidgen`, `sha384sum`
  and `tsort`.
- `nslookup` is BusyBox's full one (`FEATURE_NSLOOKUP_BIG`), which sends its
  own DNS queries: the small one needs the C library's resolver state, which
  bionic does not have.
- `tar` gives the files it extracts the owner and group numbers in the
  archive, never the ones the names in it have on the phone
  (`FEATURE_TAR_UNAME_GNAME` is off): Android's C library knows Android's
  own users and groups, such as `system`, `audio`, `input` and `nobody`,
  whose numbers are not Debian's. BusyBox's `tar` and `dd` are the app's
  only ones: it unpacks and exports containers, and makes disk images,
  with them.
- Off: `wget` and BusyBox's TLS. Trixie.apk downloads with its own curl
  (contrib/curl), so neither `wget` nor its TLS helper (`ssl_helper`) is
  used any more.
- 1.38.0's other new options are off. Two of them need a value: the loop
  device is set up with `LOOP_CONFIGURE` where the kernel has it, and with
  `LOOP_SET_FD` where not (`TRY_LOOP_CONFIGURE`, as old kernels need), and
  `httpd` and `telnetd` listen on 80 and 23 by default.

Android
-------

The program is linked with the NDK's `libc.a`, which is all of current
bionic, whatever the API level; bionic's headers for API 21 only declare
less of it. Where BusyBox expects more than they declare,
`compat/android-compat.h`, which `build.sh` includes in every file, declares
it, or defines it where bionic has no such thing (`addmntent`,
`ether_hostton`, `sigisemptyset`, the CBQ definitions Linux 6.3 dropped from
its headers); `compat/sys/kd.h` points to `<linux/kd.h>`. The patches:

- `0001-in6_ifreq-bionic.patch`: bionic's `<linux/ipv6.h>` defines
  `struct in6_ifreq`, so BusyBox's own copies are left out.
- `0002-static-bionic-libc.patch`: BusyBox has its own `getsid`,
  `sethostname`, `adjtimex` and `strchrnul` on Android, for a bionic that
  lacked them; the static program uses `libc.a`'s.
- `0003-ash-read-after-trap.patch`: in a script that caught a signal with
  `trap`, every later `read` ran for ever, using a whole processor and
  reading nothing: the shell's note that a signal had arrived was only
  cleared by its line editor. `read` clears it as it starts.
  `trixie-battery`, stopped while charging was paused, never ended.

glibc's resolver library, `libresolv`, which BusyBox links with, is part of
bionic's libc: `build.sh` gives the linker an empty one.

Because the program carries current bionic, not the one of the phone, it
does not depend on the phone's C library at all. It runs on Android 11 and
14 (moto e20, Nord N200); older ones could not be tried.
