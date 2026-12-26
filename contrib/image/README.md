What an image needs for initd
=============================

Trixie.apk starts a container with initd, which runs systemd unit files.
The app brings these files at every start (its `init` component, from
`app/src/main/assets/env/include/init/files`), and nothing else:

    the trixie-init package           (initd, its systemctl, the journal's
                                       and the logins' units and settings,
                                       and the programs that start and stop
                                       it all: contrib/trixie-init)
    /usr/local/sbin/android-default-route
    /usr/local/bin/nextcloudpi-install
    /usr/local/sbin/android-local     (no password for the app's client)
    /usr/local/sbin/trixie-xrdp, /usr/lib/systemd/system/xrdp.service.d/trixie-local.conf
                                      (xrdp.service also runs an xrdp for
                                       the app's client: on 127.0.0.1,
                                       port 3390, without encryption;
                                       port 3389 keeps TLS for other
                                       computers)
    /usr/local/sbin/apt-forky-upgrade (moves the container to Debian forky, run by hand)
    /usr/local/sbin/android-mdns, aid_inet_sync, anpower, trixie-power
                                      (the glue to Android)
    /usr/local/bin/ps                 (answers "systemd" for process 1)
    /usr/local/sbin/trixie-trouble
                                      (gathers a report on a problem, run
                                       by hand)
    /usr/local/bin/coverart, trixie-airplay-volume (AirPlay)
    /etc/xrdp/startwm.sh              (the desktop session)
    /usr/local/bin/trixie-scale, trixie-scale-inputs, trixie-screen-fit,
        trixie-text-focus, trixie-fit-dialog, trixie-fit-window,
        trixie-place-window, trixie-turn-windows, trixie-qt,
        trixie-session-sound, trixie-fb, trixie-xfwm4, chromium-fs,
        chromium-mfs
                                      (the desktop session's scripts)
    /usr/local/bin/qterminal, qt6ct, x-terminal-emulator (links to trixie-qt)
    /usr/local/bin/trixie-xrdp-build  (builds and installs the newest
                                       xorgxrdp with its mouse driver
                                       scrolling in small parts)
    /usr/local/lib/libtrixie-*.so
                                      (Trixie's libraries, prebuilt for
                                       the container's architecture;
                                       below)
    /usr/local/bin/trixie-lib-build, /usr/local/src/trixie
                                      (their source, and the script that
                                       builds them by hand with Debian's
                                       gcc)
    /usr/local/bin/trixie-turnip-build, trixie-hybris-build
                                      (build the GPU drivers by hand; the
                                       image has them prebuilt, below)
    /etc/trixie/boot                  (the hook run before initd starts)
    /etc/trixie/local                 (the hook run once every unit is up)
    /usr/lib/systemd/system/pihole-FTL.service.d/trixie-unbound.conf
    /usr/lib/systemd/system/ssh.service.d/trixie-early.conf
    /etc/chromium/policies/recommended/trixie.json (Memory Saver and Google, below)
    /etc/apt/apt.conf.d/90trixie-apt-network
                                      (keeps _apt, the user apt downloads
                                       as, in Android's network group)
    /usr/local/bin/trixie-chromium-link, /etc/apt/apt.conf.d/90trixie-chromium-link
                                      (32-bit: Chromium's faster start, below)
    /usr/local/bin/trixie-chromium-defaults, /etc/chromium.d/trixie-defaults
                                      (Chromium's page zoom, font size and
                                       theme, for every user; below)
    /usr/local/bin/trixie-chromium-menu, /etc/apt/apt.conf.d/90trixie-chromium-menu
                                      (short names in the address bar's
                                       right-click menu, below)

No device compiles anything: what the build scripts make comes prebuilt.
The image has xorgxrdp's mouse driver with the change, with
`/etc/apt/preferences.d/trixie-xrdp` holding xrdp and xorgxrdp at the
versions built, and the GPU drivers (below). The app brings, built for
each of its architectures by `contrib/libs/build.sh` with Debian's cross
compilers (`init/files/arm64` and `init/files/armv7`, `usr/local/lib`),
`/usr/local/lib/libtrixie-dialogs.so`,
`libtrixie-settings.so`, `libtrixie-statx.so`, `libtrixie-pidfd.so`,
`libtrixie-random.so`, `libtrixie-lock.so`, `libtrixie-memfd.so`,
`libtrixie-touch.so`, `libtrixie-hybris.so`, `libtrixie-clip.so` and, in
the armhf image, `libtrixie-uname.so` and
`libtrixie-time64.so`. Each has `LIB.source` beside it in the app, the SHA-256 of
its sources (`trixie-NAME.c`, `.needs`, `.gives`, in that order), and
`trixie-NAME.built` beside those sources in the container; at a
start the app copies one into the container where the container's was not
built from the sources it brings, and leaves the one alone that was
(`trixie-lib-build` writes the same stamp). A library whose stamp
does not match its sources is not copied: after changing a source, run
`contrib/libs/build.sh` before building the app. The app lists in
`/etc/ld.so.preload`, at every start, `libtrixie-uname.so` in a 32-bit container, `libtrixie-time64.so` in
one on a kernel older than 5.1 (waits with no end, which glibc fails there),
`libtrixie-statx.so` on a kernel older than 5.8 (the mount IDs forky's
systemd needs), `libtrixie-pidfd.so` on one older than 5.3 (the pidfds and
cgroup v2 lines it needs), `libtrixie-random.so` on one older than 3.17
(the `arc4random()` sshd needs in its sandbox), `libtrixie-memfd.so` there
too (the memory forky's GTK reads pictures into, through glycin) and
`libtrixie-lock.so` on one older than 3.15 (the lock systemd takes of
`/etc/passwd`).

Everything else is the image's. This folder holds what Trixie's Debian image
adds, at the paths it has in the image.

Converting an image
-------------------

`tools/to-initd.sh` does everything below to an image that still starts
with SysV init scripts. Copy this folder into the stopped container and run
it there as root:

    sh /tmp/image/tools/to-initd.sh /tmp/image

It puts every file in this folder in place (the user's own settings, such
as devilspie2's rules, go to `/etc/skel`: sysprep removes the user, and the
app makes it again from there; root's settings are a copy of `/etc/skel`
over root's own files, `.bashrc` and `.profile` included), sets the frame timing in `xrdp.ini` and
`gfx.toml`, takes the two `@reboot` loops out of `/etc/crontab`, makes
unfocused windows and windows being moved or resized opaque (xfwm4's
`inactive_opacity`, `move_opacity` and `resize_opacity` in `/etc/skel`),
removes `fastcompmgr` (a second compositor: `trixie-fb` composites) with its
session entry, the session entry `Shairport Exit.desktop` and the
translations, installs
Pi-hole's unit, removes the `/dev/null` masks of the five services the init
scripts used to start, enables the ten services, masks OpenSSH's
`sshd-keygen.service` (the first start makes the host keys), purges the removed SysV
packages, and deletes the image's own boot script, the `/etc/rc?.d` links,
`/etc/inittab` and `/etc/rc.local`, installs xrdp and xorgxrdp with
Trixie's mouse driver from the packages in `arm64/` or `armhf/`
(`usr/local/share/trixie/xrdp`, made by `trixie-xrdp-build`, see
`contrib/xorgxrdp`; the image keeps the two files there too), holds their
versions, checks that Trixie's libraries are the ones built from the
sources the app brings (it builds one with `trixie-lib-build` only where
the app had no prebuilt one of it), and installs the GPU drivers from the
prebuilt ones in `arm64/` or `armhf/` (below). It does not
install the base image's packages. If one is missing, it lists it and stops.
Start the container once with the app before running it, so the app's scripts
and libraries are there. Running it again changes nothing.

Packages
--------

Install these with `apt` in the running container, with
`--no-install-recommends`:

- `trixie-init`, the init system, replaces `systemd-sysv`. Build it with
  `contrib/trixie-init/build.sh`; its README has the `apt` command. The app
  only installs it if it is missing or a different build.
- `xfce4-notifyd` shows notifications, which `trixie-text-focus` forwards to
  Android.
- `fonts-cascadia-code` replaces Consolas.
- `vulkan-tools` has `vulkaninfo`, which `core/virgl` uses to test Vulkan.
- `xarchiver`, `7zip`, `bzip2`, `gvfs-fuse` and `wsdd` are for the file manager
  (below). trixie does not have `wsdd`, so use 2:0.8-5 from forky:
  <https://snapshot.debian.org/file/41d9cf5d33389eb0db1583f0d7b547b45454d9c9>,
  SHA-256 `c1bf28ff3af289db3fb96b0fcbea7c2aaac6edbc225e15221b21f7b2194332bc`.
- `polkitd`, `pkexec`, `packagekit` and `packagekit-tools`: polkit and
  PackageKit. The desktop's session is on seat0 (`etc/pam.d/xrdp-sesman`),
  and `etc/polkit-1/rules.d/49-trixie.rules` lets it do anything without a
  password, as sudo does.

uBlock Origin Lite comes in `/etc/skel/.config/chromium` (Chromium, below),
which is not in this repository. Make it as a user in a running container
with a network, and put the same folder, owned by root, in both images:

    python3 /tmp/image/tools/chromium-profile.py /tmp/chromium

Run the
image's `sysprep` afterwards, with the container stopped, to make the image
ready for its first start.

The same script and the same files go on the arm64 and the armhf image, with
these exceptions, in `arm64/` and `armhf/`:

- `arm64/usr/local/lib/libtrixie-shm.so` and
  `armhf/usr/local/lib/libtrixie-shm.so` are one library built for each
  architecture (see "Shared memory").
- `arm64/usr/local/share/trixie/trixie-scrcpy.deb` and
  `armhf/usr/local/share/trixie/trixie-scrcpy.deb` are the package that
  shows Android's apps in windows of the desktop, built for each architecture
  by `contrib/scrcpy/build.sh` (see `contrib/scrcpy/README.md`). `to-initd.sh`
  installs it with apt, which brings SDL 3, FFmpeg and socat from Debian, and
  keeps the file at `/usr/local/share/trixie/trixie-scrcpy.deb`: a run with
  the same file installs nothing.
- `arm64/usr/local/share/trixie/gnome-resources.deb` and
  `armhf/usr/local/share/trixie/gnome-resources.deb` are Resources, GNOME's
  system monitor, which Debian does not package, built for each architecture
  by `contrib/resources/build.sh`. `to-initd.sh` installs it as it does
  trixie-scrcpy, and apt brings libadwaita from Debian.
- `arm64/usr/local/share/trixie/xrdp/` and `armhf/usr/local/share/trixie/xrdp/`
  hold xrdp (Debian's, from trixie-backports) and xorgxrdp with Trixie's
  changes (`VERSION+trixie3`), made by `trixie-xrdp-build` in a Debian
  container of each architecture (see `contrib/xorgxrdp/README.md`).
  `to-initd.sh` installs both with apt, holds their versions in
  `/etc/apt/preferences.d/trixie-xrdp`, and keeps the two files at
  `/usr/local/share/trixie/xrdp/`: a run with the same versions installs
  nothing.
- `armhf/usr/local/lib/libgetentropy_shim.so` is only on the armhf image, as
  `/usr/local/lib/libgetentropy_shim.so` and the first line of
  `/etc/ld.so.preload`. It gives every program a `getentropy()` that works
  on a kernel older than 3.17 (`contrib/getentropy`, whose `build.sh` makes
  it).
- The armhf image's `libgcrypt20` is its own build, version
  `1.11.0-80~droid`, not Debian's. `etc/apt/preferences.d/android` holds any
  version that ends in `~droid`, so no source replaces it, backports
  included; on arm64 the line matches nothing. It gets no security updates
  from Debian.

Apart from that the two images differ only in what the architecture brings:
the `+b1` rebuilds of a few packages, `libgprofng0` and `libpulsedsp` (arm64
only), and `usr/local/bin/android-studio-aarch64-install` (arm64 only).

First start
-----------

`/etc/trixie/boot` sets a new image up at its first start: SSH host keys,
xrdp's certificate, the user's password (shown once in the app, and put on
Android's clipboard: `/etc/trixie/local` leaves it in a file of the app's
that only root reads, and the app takes it from there and removes it). When that is through it writes
`/etc/trixie/first-run-done`, and it does the set-up only while that file is
missing. `sysprep` takes the file away. The set-up also leaves
`/var/tmp/pihole-update`, and `/etc/trixie/local` then updates Pi-hole once
every service runs, before the desktop opens, printing only "Pi-hole update,
this will take a moment..." (the updater's output goes to `/tmp/p4a.log`).

The host name is not set in the image: the app sets it at every start, before
`/etc/trixie/boot` runs (its `core/hostname` component, from **Host name** in
Container setup, or without one the device's name). It gives the name to the
device, and writes `/etc/hostname` and the line in `/etc/hosts` that gives the
name the device's address, as the address can change. It also makes the name,
with a capital first letter, the full name of the app's user, which the menu shows under its search box; a
full name set with `chfn` stays, until Configure.

`usr/local/sbin/sysprep` is the image's script that makes it ready to be
archived: it stops the services when the container runs, ends what a
stopped one left running, removes the user
with uid 1100, its home, its lines in `/etc/subuid` and `/etc/subgid` and
the copies of the password files that still name it (`/etc/shadow-` and the
like), Debian's copies of its package lists in `/var/backups`,
the host keys, certificates, machine id, the kind of device in
`/etc/machine-info` (the app writes it again at a start), logs and apt's files, Pi-hole's
query log (with its `-wal` and `-shm`), its command-line password `cli_pw`
the password's hash in `pihole.toml` (the first start sets a new one),
and its copies (`gravity_old.db`, `gravity_backups`, `config_backups`), the
device's name in `/etc/hostname` (it becomes `Trixie` until the next start),
root's PulseAudio cookie (a secret made for each install) and
what programs run as root left in `/root/.dbus` and `/root/.gvfs`, and the
mark of the first start, and what the app wrote for the device
(`/etc/trixie/app-uid`, `/etc/trixie/display-scale`, `/var/lib/trixie/soc`,
`/usr/local/lib/hybris-android`), and the Android menu's
entries and icons, which are the device's own apps
(`/usr/local/share/applications/android-*.desktop`,
`/usr/local/share/trixie-android`; `trixie-android-apps` writes them again
on the next device). Export right after it: `trixie shell` into a stopped
container writes the device's name and address into it again. The user comes back with
Install or Configure in Trixie.apk, so a start on the same device needs one
of the two first.

Units
-----

The image's services run from the units their packages install in
`/usr/lib/systemd/system`, unchanged: dbus (with `dbus.socket`),
avahi-daemon, cron, ssh (OpenSSH), unbound, nqptp, xrdp and xrdp-sesman.

The phone's host name on mDNS, `NAME.local` (the host name the app
sets), is published by `etc/systemd/system/android-mdns.service`
and `/usr/local/sbin/android-mdns`, not by avahi-daemon, which the
image tool sets to `publish-addresses=no` in `/etc/avahi/avahi-daemon.conf`.
With each address avahi publishes its reverse name too
(`83.0.73.10.in-addr.arpa`), and Android 14 and later claim those for a host
of their own (`Android_<id>.local`) once an app registers a network service,
as Google Play services' Nearby does: avahi took Android's answer for a name
conflict and renamed itself (`OnePlusN200-4.local`). `android-mdns` publishes
the Wi-Fi IPv4 address with `avahi-publish -R`, without its reverse name, and
again when the address changes or avahi restarts. A reverse lookup of the
phone's address answers with Android's name. One device of a name is assumed
on the network.

OpenSSH takes no login as root, by password or key
(`PermitRootLogin no` in `/etc/ssh/sshd_config`, which the image tool sets): log in as the user and use `sudo`.

Pi-hole brings a unit too, but its installer only installs it where systemd
is process 1: it asks with `ps -p 1 -o comm=`, and in the container process
1 is Android's init. `/usr/local/bin/ps` here answers that one question with
`systemd`, in that spelling and in the long one (`ps --pid 1 --format
comm=`), and passes every other call to `/usr/bin/ps`. Put it in the image
before Pi-hole is installed and leave it there: the installer
then puts `pihole-FTL.service` in `/etc/systemd/system` and removes its init
script, and does so again at every `pihole -up` and `pihole repair`.

Unbound is Pi-hole's resolver: Pi-hole asks it on `127.0.0.1#5335`, and it
asks Quad9 (`9.9.9.9`) and Cloudflare's malware-blocking `1.1.1.2` over DNS
over TLS, whichever answers faster
(`etc/unbound/unbound.conf.d/pihole.conf`). It checks each one's certificate
for its name (`dns.quad9.net`, `security.cloudflare-dns.com`) against the
system's certificate authorities, so the queries go to them and nobody
between. Answers keep the lifetimes their owners gave them; an expired one
is given at once while Unbound asks again in the background (RFC 8767), so a
phone whose network has just come back answers from its cache. Its caches
hold 16 MB of answers and 32 MB of records (4 MB each by default), and a
name that does not exist in a DNSSEC-signed zone is answered from what the
cache already proves (`aggressive-nsec`). Unbound validates DNSSEC itself
(Debian's `root-auto-trust-anchor-file.conf`), and Pi-hole's own DNSSEC
stays off. Its messages go to the journal (`journalctl -u unbound`), with
the reason for every lookup that fails (`log-servfail`), such as a network
that blocks port 853 or a certificate that does not check.

The image tool has Pi-hole write its queries to its database every 10
minutes and keep 30 days of them (`database.DBinterval` 600 and
`database.maxDBdays` 30 in `/etc/pihole/pihole.toml`; Pi-hole's own values
are one minute and 91 days), for fewer writes to the device's flash
storage. The last minutes of the query history are lost when the device
loses power.

`etc/systemd/system/shairport-sync.service` replaces the package's unit for
the AirPlay receiver: shairport-sync plays through PulseAudio, and started
before it, it exited and used up its restarts in two seconds. This one
starts after `android-pulseaudio.service`, waits for PulseAudio's socket
(`/run/pulse/native`), and restarts after 2 seconds.

`etc/systemd/system/android-pulseaudio.service` here is Trixie's own unit.
Its messages go to the journal (`journalctl -u android-pulseaudio`), at
PulseAudio's own level, not `-v`.
It plays the container's sound into the output `android`, which Trixie.apk
reads from port 4711 and plays. A Remote Desktop session adds the client's
microphone: `etc/xdg/autostart/pulseaudio-xrdp.desktop` runs
`/usr/local/bin/trixie-session-sound`, which loads xrdp's
modules and keeps Trixie.apk's stream on `android` once the microphone has
become the default source, so the microphone is not played through the
speaker. PulseAudio moves the stream to the new default source, and a
stream moved back is left asking for a latency of 1 ms, which kept
PulseAudio waking a thousand times a second, about a quarter of one core on
a moto e20: the script loads the stream's module again instead, and the new
stream records `android.monitor` at the module's own 30 ms (about 35
wake-ups a second). Trixie.apk connects again within three seconds.
`etc/xdg/autostart/pulseaudio.desktop` disables the package's autostart entry.
It loads `module-x11-publish`, which a system-wide PulseAudio does not allow.

The session's own sound follows the session's screen: on the phone, the
user's programs play on `android`, as everything else does; on another
computer through RDP (`trixie-scale-inputs` says which), they play on
`xrdp-sink`, to that computer. PulseAudio is one server for the services too,
so its default output stays `android`, and AirPlay (shairport-sync) and the
other services keep playing on the phone. `trixie-session-sound` stays running
for the session and puts each new stream of the user's (`pactl subscribe`,
by `application.process.user`) on the session's output; `trixie-screen-fit`
runs `trixie-session-sound --move` for the streams playing when the session
moves to another screen. It ends with the session's X server, as PulseAudio
outlives it.

An output with nothing to play sleeps after three seconds
(`module-suspend-on-idle`, loaded by `android-pulseaudio.service`, and by
`trixie-session-sound` where an older image's unit does not). Without it the
remote session's output kept `xrdp-sink` sending silence all the time, which
cost a quarter to half a core on every device while nothing played. Trixie.apk's
own client asks for no sound from xrdp: the app plays the container's sound
itself.

The trixie-init package's `systemd-journald.service` runs systemd's journal,
so `journalctl` works in the container: `journalctl -f`, `-t NAME`, `-p err`,
`--since`. A link in `/etc/systemd/system` puts it in the place of systemd's
own unit, which waits for sockets only systemd as process 1 hands over. Before
journald starts, `/usr/libexec/trixie-init/trixie-journal-setup` makes what
it needs: `/etc/machine-id`, the link `/dev/log`, the mark that has it write
to `/var/log/journal` at once, and a mount on `/sys/fs/cgroup`, without which
journald exits; on a kernel without cgroup v2 (before 4.5) that is the
older hierarchy named "systemd", at `/sys/fs/cgroup/systemd`. journald 258
and newer take the root of the control groups from the cgroup v2 line of
`/proc/1/cgroup` (`0::PATH`), which such a kernel does not write; there
`libtrixie-pidfd.so` adds it for systemd's programs, from the "systemd"
hierarchy (`contrib/pidfd`).
The journal holds what programs write to syslog, what is
piped into `systemd-cat -t NAME`, and what each service prints, which initd
passes on with the unit's name: `journalctl -u xrdp`. Trixie.apk starts the
journal before the other services and stops it last. A line shows initd's
process number, as initd is the sender.
`/usr/lib/systemd/journald.conf.d/50-trixie-init.conf` keeps the journal on the device's
storage, at most 48 MB, and leaves out the kernel's messages, which on
Android are several megabytes an hour (`dmesg` has them); the unit takes
away the capability to read the kernel's audit messages for the same reason.
`Audit=` stays empty there: with `yes` or `no` journald would turn Android's
auditing on or off. `sysprep` empties `/var/log`, the journal with it, and
leaves its folders, which packages such as Samba do not make again.

`android-systemd-logind.service`, also the package's, runs systemd's login
manager in place of the distribution's `systemd-logind.service`, which the
package masks, so that each login (the desktop session, `su -l`) is a session:
`XDG_SESSION_ID` is set, `loginctl` lists it, and `loginctl session-status`
finds a process's session.
logind asks systemd, as `org.freedesktop.systemd1` on the system bus, to start
a scope for each login and the user's units;
`/usr/libexec/trixie-init/android-systemd-dbus`
(run by `android-systemd-dbus.service`) answers in
its place:

- A session's scope is a control group of its own,
  `/user.slice/user-UID.slice/session-N.scope` in the cgroup2 tree (on a
  kernel without one, in the "systemd" hierarchy), which
  takes the session's first process and so everything it starts; logind
  tells a process's session by it. The group sets no limits, and is removed
  once the session is over and its processes are gone. Android's own groups
  are left alone.
- `user-runtime-dir@UID.service` makes `/run/user/UID` when it is missing,
  without mounting a fresh one over what Trixie keeps there.
- `user@UID.service` starts `android-systemd-dbus --user` as the user, in
  place of systemd's per-user manager, and ends it when the user's last
  login is over (when logind stops `user-runtime-dir@UID.service`). It
  answers on `$XDG_RUNTIME_DIR/systemd/private`, to that user's programs
  only, for what they ask of `systemd --user`: `systemd-run --user --scope`
  runs its command in a scope, with an invocation ID, so Ptyxis's tabs open
  a shell. The scope's processes stay in their login's session, and the
  scope is over once they have ended. It runs no services: any other unit,
  `systemd-run --user` without `--scope` among them, is "not found".
- Other units are only marked started.
- Power and sleep targets are ignored, so nothing stops the phone through
  logind, and no process is ever killed.

Only root may start or stop anything through it. A unit that was never
started is "no such unit", which logind takes as not running; after a
restart it takes back the scopes that still hold processes, so open sessions
stay.
On a kernel older than 5.3 forky's logind and `pam_systemd` get the pidfds
they need from `libtrixie-pidfd.so` (`contrib/pidfd`).
`/usr/lib/systemd/logind.conf.d/50-trixie-init.conf` leaves the screen, keys, lid, virtual
terminals and idling to Android, and keeps a user's processes and shared
memory when their last session closes (`KillUserProcesses=no`,
`RemoveIPC=no`), as services of that user run on.

A unit in `/etc/systemd/system` replaces the distribution's unit of the same
name, and a link to `/dev/null` there masks it. Each unit that should start
needs a link in `/etc/systemd/system/multi-user.target.wants`:

    systemctl enable NAME        (in a running container)
    ln -s /usr/lib/systemd/system/NAME.service \
        /etc/systemd/system/multi-user.target.wants/NAME.service

Never `chmod` or `chown` `/etc/systemd/system/*`: the masks are links to
`/dev/null`, and the command changes the device itself.

D-Bus
-----

Debian's `dbus.service` passes requests to start a bus service to systemd.
There is no systemd, so `android-systemd-dbus` answers them: initd starts
the unit, or D-Bus hears at once that it can't (a masked unit). The
trixie-init package's `/usr/share/dbus-1/system.d/trixie-init.conf` cuts
the time D-Bus waits for a service from 25 seconds to 10. The app's
`/usr/local/share/dbus-1/system-services/org.freedesktop.hostname1.service`
has D-Bus start `systemd-hostnamed` itself, for `hostnamectl`.

Xfce
----

`etc/xdg/xfce4/xfconf/xfce-perchannel-xml/xfce4-session.xml` is Debian's
file with its start order changed, and with `trixie-xfwm4` in place of
`xfwm4`: it starts xfwm4 without its compositor, as `trixie-fb` draws the
windows (`contrib/fb/README.md`). The window manager, `xfsettingsd`,
`xfce4-panel` and `xfdesktop` all have priority 15, so they start together: in Debian's
order each waits for the one before it, which made the panel 3 seconds
later on a slow device. `Thunar --daemon` has priority 40, so it starts
after them and the wallpaper does not wait for the file manager. The app
installs the same file at each start (its `deploy.sh`).

The desktop's wallpaper is the dark grey of the Whisker menu's list of
programs, `#1d1d20` (the theme's `view_bg_color`), with no picture:
`trixie-screen-fit` sets xfdesktop's `image-style` and `color-style` to 0
and `rgba1` to that grey for the screen
(`/backdrop/screen0/monitorrdp0/workspace0`, and every other place xfdesktop
has settings for), once for each user, at the start of a desktop session,
and writes down that it has (`~/.config/trixie/wallpaper-grey`): a wallpaper
chosen afterwards in Xfce's Desktop settings stays. A user whose wallpaper
it made black before (`~/.config/trixie/wallpaper`) has it grey wherever it
is still black with no picture. `to-initd.sh` sets the same in `/etc/skel`,
so a new user's first session starts grey. Across the top, as high as the
panel, the wallpaper has a row of the panel's grey, `#2e2e32`, where a
window's title bar is when no window is open: `trixie-screen-fit` makes a
picture 8 pixels wide and 4096 high,
`~/.config/trixie/wallpaper-HEIGHT.png`, tiled, at the start of a session
and again when the panel's size changes, on a wallpaper that is still that
grey or the picture.

X server
--------

`etc/X11/xrdp/xorg.conf` keeps xorgxrdp out of its OpenGL mode (glamor):
`msm` is off the `DRMAllowList`, and the `glamoregl` module and `DRMDevice`
lines are commented out. A Qualcomm phone has a DRM device for its display,
which xorgxrdp takes for a GPU it can draw with; it cannot, so the X server
drew every window, and xrdp read every frame back, through software OpenGL.
With the plain framebuffer, glxgears went from 3.5 to 32 frames a second on
a OnePlus Nord N200.

It also has the second device of Trixie's mouse driver, `xrdpTouch`, a touch
screen the session feeds two-finger pinches to (see
`contrib/xorgxrdp/README.md`): the package's own configuration has it, and
this file, which replaces that one, must too.

OpenGL through the GPU
----------------------

Trixie.apk's core/gpu component picks the GPU path at every start and
leaves it in `/run/gpu/mode`: `turnip` where Mesa's Vulkan driver works on
the phone's Adreno (6xx and 7xx), where `/etc/xrdp/startwm.sh` sets
`GALLIUM_DRIVER=zink` for the session; `hybris` where the phone's own
driver loads through libhybris, for programs that ask for it (GPU.md says
how). Elsewhere, and beside hybris, the session uses
virgl where its test passes: a renderer on the Android side draws what
Mesa's virpipe driver sends over a socket. The test leaves
`/run/virgl/ok`, and startwm then sets `GALLIUM_DRIVER=virpipe` and
`VTEST_SOCKET_NAME`. Where Mesa would offer only OpenGL ES 2 because the
GPU cannot draw into the packed float format, which OpenGL ES 3 does not
ask of it (older Malis), the test also leaves `/run/virgl/env`, a
variable a line, which startwm exports: OpenGL ES 3 then. Without the
GPU (Android older than 7, a GPU driver without OpenGL ES 3, a renderer
that does not start) the session keeps software rendering.

The app's GPU setting (`GPU_DRIVER` in its cli.conf) names the path
instead, and the mode is then `turnip`, `hybris`, `virgl` or `software`.
For the last two startwm sets `VK_DRIVER_FILES` as well, so that Vulkan
does not go to Turnip on an Adreno: to Venus, or to Mesa's lavapipe where
it is installed.

Vulkan goes through the same renderer (Venus) where the GPU is not one
Turnip drives: Mesa's virtio Vulkan driver, which the image has beside
Turnip, sends it over the socket. core/virgl lists the
Vulkan devices with `vulkaninfo` while the container starts, before the
desktop does (or uses the last start's list, see Hooks), and keeps the list in `/run/virgl/vulkaninfo`; where
Venus's device is in it (Android 8 and newer, a Vulkan 1.1 driver) it
also leaves `/run/virgl/vulkan`, whose variables startwm exports
(`VN_DEBUG=vtest`, and `MESA_VK_WSI_DEBUG=sw`, as the X server has no
DRI3). The session runs no test of its own.

The drivers are in every image, prebuilt for its architecture: Turnip
and the virtio Vulkan driver (`libvulkan_freedreno.so`,
`libvulkan_virtio.so` and their ICD files in `/usr/local`), and libhybris
(`/usr/lib/hybris`). Neither build holds anything of the device it ran
on, so one serves every device of an architecture: Turnip in Mesa 26.1
knows the Adreno 6xx, 7xx and 8xx (an Adreno 5xx or older fails its test
and takes the next path), and libhybris carries its linker for each
Android generation and picks the device's at run time. `to-initd.sh`
unpacks `arm64/` or `armhf/` `usr/local/share/trixie/gpu/turnip.tar.gz`
and `hybris.tar.gz` where each one's `.sha256` is the SHA-256 of the
`trixie-turnip-build` or `trixie-hybris-build` the app brings, and builds
the driver on the device with that script only where it is not (hours,
and the network). `/usr/local/share/trixie/gpu/NAME.sha256` in the image
says which script made what it has. To make new ones after changing a
build script, run the script in a container of each architecture, then
`tools/gpu-pack.sh` there, which packs what it installed into those
files. A build removes what it installed for itself afterwards (unless
`--keep`), so an image has no compiler: neither `gcc`, `make` nor any
`-dev` package.

The image needs `mesa-utils` for the test (`eglinfo`), `vulkan-tools` for
Venus's (`vulkaninfo`), and a Mesa with the virgl and zink drivers, which
Debian's has. Software as the setting, or `touch /etc/novirgl`, turns all
of it off; GPU.md says how to do it for one program.

`etc/chromium.d/trixie-gpu` owns Chromium's rendering flags (it is read
after `default-flags` and takes out any rendering flag an earlier file
set). Under Turnip Chromium draws pages and puts the window together on
the GPU, with ANGLE on Zink (`--ignore-gpu-blocklist
--enable-gpu-rasterization`): on an Adreno 619 a 1080p video took a third
less of the processor and dropped no frames. Under libhybris, where the
phone's driver has OpenGL ES 3.0 (`/run/gpu/gles`), it does the same with
ANGLE on that driver (libhybris's variables and `--use-gl=angle
--use-angle=gles-egl --disable-gpu-sandbox`): GPU.md has the figures.
Everywhere else it draws in software (`--enable-unsafe-swiftshader --disable-gpu`), also where virgl
works: through virgl, Chromium took more of the processor for the same
video and pages. The file gives the figures. Video is decoded on the CPU
either way.

On the GPU, `trixie-gpu` also keeps Chromium from timing its frames with the
GPU's own clock (`--disable-gl-extensions=GL_EXT_disjoint_timer_query,...`).
Chromium takes a frame whose time is a hair before its draw, or after now, for
one never shown, and with Turnip's clock that is about every second frame.
Full screen needs to hear that its "To exit full screen" box was shown: 150
left the box on the video for good, and 151 and newer leave full screen by
themselves after 1.5 seconds. On an Adreno 619 Chromium 156 fell out of full
screen 10 times in 20 with the GPU's clock, and never in 20 without it.

Chromium stays at 150 (`etc/apt/preferences.d/trixie-chromium`), the last
version that does not leave full screen by itself. Debian's mirrors have the
newest version only, so `to-initd.sh` takes 150's packages from
snapshot.debian.org. The pin also holds back Chromium's security updates: to
have them, delete the file and run `apt update && apt install chromium`.

`etc/chromium.d/trixie-keyboard` adds `--force-renderer-accessibility=form-controls`:
Chromium then reports which form field in a page has the focus to the
desktop's accessibility bus, so Android's keyboard opens and closes by itself
in web pages too (`/usr/local/bin/trixie-text-focus`). Only form fields are
reported, not all of a page, which would slow Chromium down.

`etc/chromium.d/trixie-scrollbars` adds `--hide-scrollbars`: pages have no
scrollbars, as GTK and Qt programs have none here, since a finger drags the
page itself. A page still scrolls by the wheel, a finger and the keys. The
app puts the file in the container at every start, so a container from an
older image has it too.

`etc/chromium.d/trixie-touch-ui` adds `--top-chrome-touch-ui=enabled`:
Chromium's tabs, buttons and address bar are sized for a finger, as on a
tablet. Pages are not changed.

`/etc/chromium.d/trixie-touch`, which the app puts in the container at every
start, has Chromium leave out the mouse moves the X server makes of touches,
show no tooltips, and keep its window no wider than the screen where
Android's font size is large (`contrib/touch`).

`etc/chromium.d/trixie-sandbox` adds `--no-sandbox` in the 32-bit (armhf)
image. The phones that need it have kernels older than Linux 3.17, without
the `getrandom` system call; the Rust code in Chromium then reads
`/dev/urandom`, which a page cannot open inside Chromium's sandbox, and the
page's tab crashes. Chromium warns about the flag at each start.

`etc/chromium/policies/managed/trixie.json` sets Chromium's
`CommandLineFlagSecurityWarningsEnabled` policy to false, so Chromium no
longer shows "You are using an unsupported command-line flag" at each start
for `--disable-gpu-sandbox`, and installs uBlock Origin Lite (the content
blocker, `ddkjiahejlhfcafbddmgiahcphecmpfh`) for every user
(`ExtensionSettings`, `normal_installed`): Chromium keeps it up to date from
the Chrome Web Store, and fetches it from there for a profile that does not
have it. A user can turn it off, but not remove it. A new user's profile has
it already, in `/etc/skel/.config/chromium`, as a new profile otherwise
shows pages for 10 to 25 seconds before anything is blocked. That folder
(42 MB) is made by `tools/chromium-profile.py`, which has Chromium install
the extension in a new profile and keeps only what belongs to it: its files,
rules and content scripts, its entry in `Preferences` beside the settings of
`/etc/chromium/master_preferences`, and the `First Run` file, without which
Chromium would make the profile anew at its first start. Debian's
`webext-ublock-origin-chromium` is uBlock Origin itself, a Manifest V2
extension, which Chromium no longer runs. With a policy set, Chromium's menu
says it is managed by an organization.

`/etc/chromium/policies/recommended/trixie.json`, which the app brings at
every start (above), turns on Chromium's Memory Saver at its Maximum savings
(`HighEfficiencyModeEnabled`, `MemorySaverModeSavings` 2, as recommended
policies): tabs left in the background give up their memory soonest, and
reload when they are opened again, which leaves more of a phone's memory to
Android and the desktop. Being recommended, not mandatory, the user can still
turn it off, or choose Moderate or Balanced, in Settings > Performance.

The same file makes Google the search engine (`DefaultSearchProvider...`), in
place of DuckDuckGo, Debian's. With Google a new tab is Chromium's own page,
whose background can be set (below); with another it is that engine's web
page. The user can choose another in Settings > Search engine.

Shared memory
-------------

Android's kernels are built without System V shared memory, which X's
MIT-SHM extension rests on: without it a program hands every image to the X
server through its socket, copied into the kernel and out again, in memory
that is new for every frame. A full-screen video in Chromium, whose
compositor draws on the processor (`etc/chromium.d/trixie-gpu`), is then
about 10 MB a frame through the socket, and Chromium dropped half the
video's frames.

`/usr/local/lib/libtrixie-shm.so`, listed in `/etc/ld.so.preload`,
gives every program `shmget()`, `shmat()`, `shmdt()` and `shmctl()` on top of
files in `/dev/shm`, so Chromium and the X server share each frame's memory
as they would with the kernel's. On a kernel that has System V shared
memory it passes every call on unchanged.

Its source is `contrib/shm/trixie-shm.c`, which says how it works. The image
holds only the built library: `tools/to-initd.sh` copies the one for the
image's architecture, `arm64/usr/local/lib/libtrixie-shm.so` or
`armhf/usr/local/lib/libtrixie-shm.so`. `contrib/shm/build.sh`, run in a
Debian 13 system of each architecture, builds them.

It is made for the way X programs use shared memory: a program makes a
private segment, marks it for removal and passes its number to the X
server, which attaches it. A private segment's file goes when its creator
detaches it; the files of programs that ended without detaching go at the
next private `shmget()` of any program, at most every ten seconds. Other
uses work with limits: a segment's attach count (`shm_nattch`) counts only
the asking program's own attachments, `ipcs` lists nothing, and a keyed
segment's number keeps only the key's low 30 bits. A program that relies on
the count, as PostgreSQL does to find an old server, needs more than this.

Qt programs use MIT-SHM too: `/etc/xrdp/startwm.sh` no longer sets
`QT_X11_NO_MITSHM`, which kept them off it.

With it, full-screen Chromium shows 24 of a 30-frame video's frames a second
on the N200 (13 to 17 before), and 48 of a 60-frame one on the e20. What
reaches the phone's screen is then bounded by the desktop's own path: Xorg
captures the next frame only once xrdp has encoded the last.

Frame rate
----------

The app's own client gets the desktop's picture through shared memory, not
through xrdp: nothing is encoded or decoded on the way. `startwm.sh` starts
`/usr/local/bin/trixie-fb`, which copies the rows of the screen that change
(DAMAGE and MIT-SHM) into memory the client made, and the client draws them
on a surface under its session view (`contrib/fb`). While frames arrive that
way the client has xrdp send no picture (RDP's Suppress Output); the
keyboard, the pointer, sound and the clipboard stay with xrdp. An animation
that xrdp brought to the screen 8 to 9 times a second shows 58 to 59 times
on a Fire 7 and a Fire HD 8, and a full-screen video in Chromium on a Razer
Phone 2 (2560x1440) 18 times instead of 5 to 8, where Chromium's own
drawing is then the limit. `touch /etc/nofb` keeps the picture with xrdp.

When `trixie-fb` is not there or stops, the client shows xrdp's picture, as
RemoteFX in xrdp's graphics pipeline: the device draws, encodes and decodes
on the same cores, and xrdp's RemoteFX encoder takes about half the time of
its H.264 one there, for as many frames. RemoteFX keeps xrdp's own timing,
`rfx_frame_interval=32` in `/etc/xrdp/xrdp.ini`, at most about 30 frames a
second.

A computer that connects through RDP gets H.264, which xrdp prefers
(`/etc/xrdp/gfx.toml`). `h264_frame_interval` is the least time between two
of its frames, in milliseconds: the image sets 33, 30 frames a second, and
tells the H.264 encoder the same (`fps_num = 30`, `[x264.default]`), so that
a remote session leaves the phone's cores to its programs. The encoder has
as many threads as the device has cores (`threads = 0`): the work for a frame
stays the same, and it is ready sooner. The X server's driver converts the
picture for it with NEON, and captures one frame while the one before is
encoded (`contrib/xorgxrdp`). xrdp sends up to 8 frames that the computer has
not confirmed yet, where its own number is 2, so a short pause of the Wi-Fi
does not stop the picture: `trixie-xrdp` sets `XRDP_GFX_FRAMES_IN_FLIGHT`, and
a line with it in `/etc/default/xrdp` sets another number, 1 to 16.
`normal_frame_interval=40` is xrdp's own, for a client without the pipeline.

Notifications
-------------

`to-initd.sh` installs Xfce's notification server, `xfce4-notifyd`: the
notifications programs send (through libnotify, which the image has, or
straight over D-Bus) show on the desktop. `trixie-text-focus` watches the
session bus for them and passes each to Trixie.apk, which shows it in
Android's notifications while the desktop is not in front; a tap brings
the desktop back.

A notice opens at the top of the screen, where the panel covers the first
part of it: `trixie-scale` has what it says start below the panel, in the
GTK style sheet it writes for the panel's height.

Programs that are starting
--------------------------

A program started from the menu or the panel shows at once as a button in the
panel's taskbar, its icon under a turning ring, until its own button takes
that place. Xfce's own taskbar has no such thing: it knows a program from its
first window on, and only turns the mouse pointer into a busy one, which a
touch screen does not show.

`trixie-text-focus` (`Starting`) hears of each start through the
freedesktop startup notification, which Xfce sends for every menu entry with
`StartupNotify=true`, and writes the icons of the programs starting on the
root window (`_TRIXIE_STARTING`); `libtrixie-dialogs.so`, in the panel,
draws the buttons, and takes one away as the taskbar draws a new button of
its own. With no window, a button stays until the program says its start
is over, and after that for as long as it runs (its processes have the start's
ID in `DESKTOP_STARTUP_ID`), as it may say so long before its window is there;
30 seconds at most in all.
`to-initd.sh` writes
QTerminal's and Htop's entries again in `/usr/local/share/applications` with
that line, which Debian's lack, and Android apps' entries have it. A program
whose entry lacks it starts as before, with nothing shown.

Fonts
-----

The desktop's fonts are free ones from Microsoft, under the SIL Open Font
License: Selawik, Microsoft's free stand-in for Segoe UI with its metrics,
for its text and title bars, and Cascadia Mono (`fonts-cascadia-code`),
Microsoft's successor to Consolas and Windows Terminal's font, for
terminals and code. The image had Microsoft's Segoe UI, Consolas and Lucida
Console, which may not be passed on.
`to-initd.sh` installs Cascadia Mono's package and Selawik from Microsoft's
release (1.01, five weights from Light to Bold, no italics), with its
licence from the same repository, both checked against their SHA-256; they
go to `/usr/local/share/fonts/selawik`. Selawik has Latin letters only
(Western and most Central European ones): what it lacks, as Greek or
Cyrillic, comes from DejaVu Sans, and GTK slants its upright letters for
italics. `to-initd.sh` removes `/usr/share/fonts/truetype/Android` and
puts the new names in the settings that named the old ones (xsettings, xfwm4's title font, qt6ct and
QTerminal, in `/etc/skel`, which root's settings are copied from);
`etc/skel/.config/dconf/user`, the
GNOME programs' settings, names them too. It also has Ptyxis's window size,
80 by 24, for who installs it: a new user has none saved, and Ptyxis then
asks its terminal for 0 columns as it first opens, an error in the log.
`etc/fonts/conf.d/30-trixie-fonts.conf` gives Selawik or Cascadia Mono to
whatever still asks for one of the old fonts, as a web page can.

The file manager
----------------

- Archives: `xarchiver` does the work for Thunar's archive menu
  (`thunar-archive-plugin`). `7zip` and `bzip2` add those formats.
- Windows computers under Network: gvfs finds them with `wsdd`. It can take up
  to 20 seconds for the list to fill. `/usr/local/bin/wsdd` runs it on IPv4
  only, because gvfs cannot open link-local IPv6 addresses.
- `.local` names of Windows computers: `to-initd.sh` sets
  `check-response-ttl=no` in `/etc/avahi/avahi-daemon.conf`. Windows sends mDNS
  replies with a TTL of 1, which Avahi otherwise drops.
- Network shares in any program: `gvfs-fuse` mounts shares opened in Thunar
  under `/run/user/UID/gvfs`, so programs without gvfs support, such as
  Chromium, can open the files.

Look
----

Every window looks alike, whatever draws it: in the GTK theme's colours
(Trixie.apk, which is adw-gtk3-dark in `/usr/share/themes/Trixie.apk`,
where GTK 2 looks too), with flat title bars in its header bar grey
(`#2e2e32`, `#222226` while inactive) and square title buttons as wide as the bar is high, side by side with no gaps, with
thin glyphs and a red close button under the pointer.

- The window manager's title bars (Thunar, Chromium, Qt programs) are the
  Trixie.apk theme's window theme, `usr/share/themes/Trixie.apk/xfwm4`:
  flat, with square corners and no highlight along the top, drawn at twice the size of the
  title bars of a 280-dpi screen, so that `trixie-scale`'s copy for a
  phone's panel is scaled down, not up, and its lines stay sharp.
  `to-initd.sh` puts it in the image.
- GTK 3 and GTK 4 programs that draw their own title bar (gedit, Settings)
  draw its buttons from `trixie-headerbar.css`, which `trixie-scale` writes
  for the panel's height (see "Hooks"), with the glyphs from
  `usr/local/share/icons/hicolor/scalable/actions/trixie-title-*-symbolic.svg`,
  and their header bar has no line below it; their windows have square
  corners, as the window theme's, where the GTK theme rounds those of a
  window that is not maximized. The GTK theme and the window theme are one
  folder, `/usr/share/themes/Trixie.apk`, so Appearance lists it once;
  `/usr/share/themes/Default` keeps only xfwm4's own window theme, the
  package's (GTK 4 has a built-in theme called `Default` that it would take
  before one of that name). `etc/skel/.config/gtk-4.0/settings.ini` asks for its dark
  variant, and "Set matching Xfwm4 theme" (`SyncThemes`) is off in
  `/etc/skel`'s xsettings, so choosing a style never changes the window
  theme that `trixie-scale` sizes for the panel. Turning that switch off
  sets xfwm4's own theme, `Default`, whatever the window theme was; its
  title bars are not scaled to the screen, so `trixie-scale` takes `Default`
  for the image's theme and `trixie-screen-fit` puts the scaled copy back,
  in a running session and at the start of one.
- Qt programs (QTerminal, qt6ct) are drawn by Fusion with the theme's
  palette (`usr/local/share/qt6ct/colors/trixie-adw.conf`) and a style sheet
  that draws their buttons, lists, tabs, check boxes and fields as GTK's,
  flat and rounded, with sizes in em so that they follow the font
  (`usr/local/share/qt6ct/qss/trixie-adw.qss`, its marks and arrows as
  PNGs in `trixie-adw/`: Qt here has no SVG image plugin). The menu bar and its
  menus have names as large and as far apart as GTK's, which
  `libtrixie-dialogs.so` makes larger for a finger: the bar's a fifth larger
  than the font, every menu's a fifth larger again. Names
  have no underlined letters (the Alt key's shortcuts), as GTK's until Alt
  is held. A dialog's buttons have no icons, and OK is as wide as Cancel. They have
  no scrollbars (as GTK's, below): a finger drags the view itself. QTerminal draws no frame
  around the terminal that has the focus, and has no menu bar (a right-click's
  "Toggle Menu" brings it back); the app sets that for a new user of an older
  image too (`core/profile`). `to-initd.sh` sets these in
  qt6ct's settings in `/etc/skel` (`underline_shortcut=0` for the letters).
- The panel is in the title bars' grey, at the top left of the screen and
  locked there (`etc/skel/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-panel.xml`).
  The Whisker menu shows its categories as icons without names, as large as
  its applications' icons. Ristretto is in Accessories and Volume Control in
  System, where each would otherwise have a category of its own, Graphics and
  Multimedia, and the phone's own apps are in Android, each opened in a window
  of its own (`etc/xdg/menus/xfce-applications.menu`; the category's entries,
  its folder entry and its icon come with the app, `trixie-android-apps`,
  which `/etc/trixie/local` runs at every start and cron every 10 minutes).
  `to-initd.sh` adds Android to the menus menulibre left in `/etc/skel` and
  the users' homes, which list the categories one by one.
- Chromium has the window manager's title bar, as every other window: a new
  profile takes `"custom_chrome_frame": false` from
  `/etc/chromium/master_preferences`, which `to-initd.sh` sets ("Use system
  title bar and borders" in Chromium's appearance settings). Its own would
  draw the header bar's buttons and a border of its own. It takes the font size
  "Large", the theme "Classic", no AI Mode button and no home button from there too.

Hooks
-----

`/etc/trixie/boot` and `/etc/trixie/local` are run with `start` before initd
starts and after every unit is up, and with `stop` in the reverse order. The
app brings both at every start (their source is
`app/src/main/assets/env/include/init/files/common/etc/trixie/`), so a new
app changes them without a new image; what a user adds goes in
`/etc/rc.local` and `/etc/rc.shutdown`, which `/etc/trixie/local` runs.
What they print is shown in the app. They must not start or stop services,
and must not install a systemctl.

A start uses what an earlier one found out, and waits for little else:

- The app keeps a list of what it put in the container, with sizes and
  times, in its `init-state` file. While nothing in it has changed, on either
  side, it copies and compares nothing.
- core/gpu tests its path at every start (a quarter of a second). What
  core/virgl's test found is kept in the app's `virgl-kept` folder and used
  until Android, the drivers or the setting change, where the desktop draws
  another way; a result without OpenGL or Vulkan only until Android restarts.
- `/etc/trixie/boot` keeps its part in `/var/lib/trixie/start`, which
  `sysprep` removes. What it sets in Android (below) is set once for each
  time Android starts, each install of the app and each version of the
  script. Android's screen, its font size and the processor's name are the
  last start's until Android has answered again, in the background; the
  desktop's session waits for the screen's answers, so a change counts at
  once. The clock is set in the background too, once there is a network: a
  start does not wait for one.

At a stop the desktop user's programs are asked to end before xrdp's session
manager stops (`systemd-services`), and have three seconds for it.

`/etc/trixie/boot` empties `/tmp` at every start, but for `/tmp/.opcache`:
NextcloudPi points PHP's opcache file cache there
(`opcache.file_cache`) and makes the folder only when it is installed, and
php-fpm does not start without it.

`/usr/local/bin/nextcloudpi-install` installs NextcloudPi. The app brings
it at every start (above), so a new app brings a new one without a new
image. Run it as the desktop user; it uses `sudo`. It:

- asks before it starts, warning that any Nextcloud data already in the
  container is deleted;
- drops the `nextcloud` database an earlier install left, finished or not,
  starting MariaDB for it: NextcloudPi's installer stops at an existing one
  ("The 'nextcloud' database already exists"), so an install that failed
  partway could not be run again;
- unmasks the services it masks at its end (below), which an earlier install
  masked, and enables `smartmontools` without starting it, which makes its
  other name, `smartd`: NextcloudPi's installer disables `smartd` and
  stopped at "unit smartd.service not found"; the end masks them again;
- removes NextcloudPi's settings from an earlier install
  (`/usr/local/etc/ncp-config.d`): its installer keeps their values over its
  own defaults, and an install leaves the admin password in them empty, so
  the next one stopped at "Set an admin password.";
- runs NextcloudPi's own installer with its 30-second countdown cut to its
  last 3-second step, and with the prefix of Nextcloud's tables `oc_` where
  NextcloudPi's library reads none: it reads the prefix from `config.php`
  with PHP, which on an install run again is there while `config.php` may
  not be, and an empty prefix stopped the installer at "Table
  'nextcloud.appconfig' doesn't exist";
- writes a drop-in that has the AI workers (`nextcloud-ai-worker@.service`)
  require redis and start after it, which their unit does not say;
- publishes `nextcloudpi.local` on mDNS, which NextcloudPi expects from a
  device named `nextcloudpi`, with `avahi-publish` from `avahi-utils`, which
  the image has to bring. A service, `nextcloudpi-mdns`, follows the phone's
  address; a second phone on the network takes `nextcloudpi-2.local` (then
  `-3` and so on), which Nextcloud is told to trust in `trusted_domains` slot
  16;
- adds the phone's network to Nextcloud's `trusted_domains` as a wildcard
  (`10.73.0.*`; Nextcloud knows no CIDR), in slot 15, which NextcloudPi does
  not use;
- masks the services NextcloudPi brings that a phone's container must not or
  cannot run: `dphys-swapfile`, which makes a swap file (swap is the phone's
  kernel's, not the container's), `dnsmasq`, which would take port 53 from
  Pi-hole's FTL, `nfs-server`, which needs the kernel's NFS server,
  with its helpers (`nfs-idmapd`, `nfs-mountd`, `nfsdcld`, `nfs-blkmap`,
  `rpc-statd`, `rpc-statd-notify` and `rpcbind`), whose processes it also
  stops, and `smartmontools`, which has no disks to watch; then restarts FTL, in case dnsmasq had the port meanwhile;
- on a 32-bit ARM image, has Apache make its locks as files in its own folder
  (`Mutex file:${APACHE_LOCK_DIR} default`, in
  `/etc/apache2/conf-available/trixie-mutex.conf`): that build's default,
  System V semaphores, is not in Android's kernel, and with SSL on Apache did
  not start;
- turns PHP's `sysvsem` off (`phpdismod sysvsem`) and restarts php-fpm:
  Nextcloud limits how many previews it makes at once with System V
  semaphores, which Android's kernel does not have, and logged
  "sem_get(): Failed for key 0x7ea: Function not implemented" for each
  preview. Without the extension it does not try; previews are made as
  before;
- restarts NextcloudPi's push service (`notify_push`): the installer starts
  it and then gives Redis a new password, so the running service failed to
  log in every second and logged each try;
- starts Postfix, which NextcloudPi installs and enables but which was never
  started: without its queue folders, each mail from cron left a `postdrop`
  that tried again every ten seconds for good;
- makes fail2ban ready, which NextcloudPi installs and leaves off until it
  is turned on in `ncp-config`: its bans go through Android's iptables
  (`unchroot iptables`, in `/etc/fail2ban/action.d/iptables.local`), as
  Debian's cannot change Android's firewall, and close every port to a
  banned address (`type = allports`, in `iptables-multiport.local`), as a
  phone's kernel can lack the multiport match. The script does not turn
  fail2ban on, and stops it: its package starts it during the install;
- restarts Apache, so that it serves NextcloudPi's activation page, which
  shows the generated passwords: NextcloudPi's installer turns that page on
  after Apache's last restart, and Apache went on serving Nextcloud's login
  page.

Pi-hole's web interface stays on ports 53080 and 53443 (`webserver.port` in
`/etc/pihole/pihole.toml`), clear of NextcloudPi's Apache on 80 and 443.

`/etc/trixie/boot` also grants Trixie.apk the permissions Android would ask
the user for (`pm grant`): recording sound and reading and writing the
device's storage, which its desktop client passes to the desktop, and showing
notifications (Android 13 and newer), which its keep-alive service needs.

`etc/skel/.config/gtk-3.0/gtk.css`, a new user's GTK style sheet, imports
`trixie-headerbar.css` (below), hides tooltips (`gtk-4.0/gtk.css` does both
for GTK 4 programs), keeps the search field of a
file dialog from making it wider than the screen, and marks the panel's
pressed buttons (the window in front's in the window list, the menu's while
it is open) with a square with slightly rounded corners, where the theme's
24-pixel rounding made a circle on the panel's square buttons. While the
app's client shows its own button, the triceratops, the menu's button has no
icon and is not marked (`libtrixie-dialogs.so`): at the screen's right edge it
would be an empty square beside the triceratops. The Whisker
menu shows its categories as icons without names, with 10 pixels of room
above and below them, not a button's 4. The menu is opaque (`menu-opacity`
100 in the panel's settings in `/etc/skel`), and the pane with its
categories is 5% of the way from the window's colour to white
(`mix(@window_bg_color, white, 0.05)` in the same `gtk.css`), so it stands
apart from the list of programs.

`trixie-headerbar.css`, which `trixie-scale` writes in `~/.config/gtk-3.0`
and `~/.config/gtk-4.0` at every session start, so that it reaches a user
whose `gtk.css` came from an older image, also hides scrollbars, widens
a button in the Whisker menu, and gives GTK 4's menus (what a right-click, a
long press, opens in Resources) the larger names, the room between them and
the colours that `trixie-dialogs` gives GTK 3's. A scrollbar is hidden, in GTK 3 and GTK 4
alike: a finger drags the view itself (one-finger scrolling in Trixie.apk's
client), and a hidden scrollbar takes no room (1 pixel in GTK 3, none in GTK
4); its selectors outweigh the scrollbar sizes an older `gtk.css` gave. The
Whisker menu's button for Xfce's settings, at its bottom right, is 5 times
the text size wide (`min-width: 5em`), easy to tap: it was as narrow as its
icon; it is 10% of the way from the window's colour to white, so that where
to tap shows. The 10 pixels of room above the first row of programs have the
list's own colour, so that nothing shows between the panel and the list.

Super+Space opens the Whisker menu and closes an open one (the client's
toolbar button sends it). Super+Shift+Space is what Android's Home sends
with Trixie.apk Launcher, and always brings the menu on its Favorites with
an empty search field, open or not. Neither is a shortcut of the desktop's
(`trixie-screen-fit` takes away the ones an older Trixie set):
`libtrixie-dialogs.so`, in the panel's process that has the menu, takes the
keys itself. While the menu is closed it grabs the keys and opens the menu
as the panel's "popup" does, with no program started; while the menu is open
it lets the key go, so that the key comes to the menu and nothing takes the
menu's focus (Whisker closes when it loses the focus, as it would to a
shortcut's grab), and takes it there before a space is typed into the search
field. Another program's open menu (a window's, a program's own) has the
keyboard to itself, and neither the grab nor the Whisker menu gets the key
then: so the key is acted on as the X server's raw key events (XInput 2),
which come whoever has the keyboard, and a menu that has the keyboard is
sent Escape first (XTest). The search field's cursor does not blink, so an
open menu left alone gives the screen no new pictures. A user whose buttons
still ran `trixie-power` directly gets `trixie-power-ask` at the next
session.

Beside it at the menu's foot are a restart and a power-off button, for the
device itself. Each runs `trixie-power-ask` (`restart`, `off`), which asks
on the whole screen, 90% opaque so that the desktop shows through, and
counts 30 seconds down before it goes ahead; its one button goes ahead at
once, and a tap anywhere else cancels, which goes back to the Whisker menu,
opened again. The three buttons at the menu's foot stand 8 pixels apart
(`trixie-scale`) and take a finger held on them, not a tap
(`whisker_hold` in `trixie-dialogs.c`): what the menu does on a button's
click is blocked, and the held finger, which the client sends as a right
click, lets one click through. The client sends that right click as soon
as the hold is felt, not when the finger is lifted, also with one-finger
scrolling: `trixie-dialogs.c` names the buttons' places on the menu's window
(`_TRIXIE_HOLDS`), and `trixie-text-focus` tells the client that the finger
is on one of them ("title N 2"). A mouse's left button held on one for half
a second does the same, before it is let go. Going ahead runs
`/usr/local/sbin/trixie-power` as root through `/etc/sudoers.d/trixie-power`.

In the menu a program's name is 6 pixels below its icon (`whisker_icons` in
`trixie-dialogs.c`): the room between the cells of the icon view's items,
which Whisker leaves at none and no style sheet sets. The rows of programs
are 16 pixels apart, 10 more than GTK's own (the icon view's `row-spacing`).
GTK takes a tap for a program's only on its icon or its name, which left the
room between those two and all the room between programs dead. A tap there is
moved to the nearest point of the nearest program (`icon_event` in
`trixie-dialogs.c`), so the programs' areas meet halfway, without a gap and
without one over another, and nothing is drawn elsewhere; a finger held there,
the right click, counts the same way. Each area ends as near on a side without
a neighbour, so the menu's empty room opens nothing.

When the screen changes height and keeps its width, as when the app has the
desktop end at Android's keyboard, the open menu changes height by as much
at once (`menu_screen_changed` in `trixie-dialogs.c`), and
`trixie-screen-fit` then sets it to the work area (`resize_menu`) and leaves
the scale alone: it is the screen's, not that of the room the keyboard
leaves. The menu is closed and opened again only when the screen's width
changes, as when the device turns.
That script asks the app (a broadcast to its
`ActionReceiver`), which closes the desktop's client at once
(`SessionActivity.closeForPower`) and stops the container as its STOP button does, every
service in turn, and then has Android restart or power off as its own power
menu does: `am start -a android.intent.action.REBOOT`, or
`com.android.internal.intent.action.REQUEST_SHUTDOWN` followed by Android's
`ShutdownActivity`. The settings are in the image's panel settings in
`/etc/skel`; a user made before them gets them once from `trixie-screen-fit`. The
commands `reboot` and `poweroff` (`/usr/local/sbin`, with links in
`/usr/sbin` that `/etc/trixie/boot` makes) do the same from a terminal.

The same module leaves half as much room again between a program's icon and
its name in the Whisker menu (`whisker_spaced`: the icon view's `spacing`).

The desktop looks the same on every phone: the image's settings are made for
the moto e20's 280 dpi, and on another screen every size is scaled by
density/280. `/etc/trixie/boot` reads, at every start, in the background and without changing
anything in Android, the screen's density and short side, both as Android
uses them, so a "Display size" set in Android's settings counts, and
Android's font size, all from `dumpsys window` (on an Android whose report
lacks them, from `wm density`, `wm size` and `settings get system
font_scale`, which take a second each on a slow device), and writes them to `/run/trixie/density`, `width` and `font-scale`. On a
narrow screen the scale is held down so that the desktop stays at least 600
pixels wide at 280 dpi. On a phone (a short side under 3.5 inches) it is
raised so that the desktop is at most 672 pixels wide at 280 dpi, as on a
1080-pixel screen at 450 dpi: phones of one size report densities that
differ more than their screens do, and the e20, 720 pixels at 280 dpi, would
otherwise show a smaller desktop than other 6.5-inch phones. Android's font
size scales the text alone, as it does Android's apps. When a session starts
on other values than the settings were last scaled for (`~/.config/trixie/scale-inputs`),
`/etc/xrdp/startwm.sh` runs `/usr/local/bin/trixie-scale` with what
`/usr/local/bin/trixie-scale-inputs` gives, which scales, before
Xfce reads them:

- Xfce's DPI (160 at 280 dpi), which sizes all text, Chromium included;
- each panel's size and icon size, and the Whisker menu's icons;
- the desktop's icons, Thunar's icon zoom and its side pane's icons;
- the cursor;
- the title bars and window borders: a copy of the window theme with its
  images and offsets scaled (`~/.local/share/themes/Trixie.apk-scaled`), its
  title bars as high as the panel (67 pixels at 280 dpi, where the theme's
  own are 102; its buttons and borders follow them), and again when the
  panel's size is changed (`trixie-screen-fit` runs `trixie-scale
  --title-bars` a second after its last change), chosen
  instead of `Trixie.apk` (a theme the user picked stays);
- the title bar a GTK program draws itself (a header bar, as gedit's): a
  style rule, `headerbar { min-height: … }`, for the panel's size (less
  the border of 1 pixel that GTK 3 adds below the bar), in
  `trixie-headerbar.css` in `~/.config/gtk-3.0` and `~/.config/gtk-4.0`,
  which the user's `gtk.css` there imports, with its title buttons as the
  window theme's, as wide as the bar is high (see "Look"). `trixie-scale` writes it with the
  title bars; a program reads it when it starts. The
  copy of the window theme is made again when the theme's files are newer
  than it;
- Qt programs such as QTerminal: Xfce's DPI, which Qt scales by (its DPI
  over 96) and follows while it runs. When GTK's scale is above 1 (below),
  `Xft/DPI` is the desktop's DPI times GTK's scale, as Qt needs, and
  `Gdk/UnscaledDPI` the desktop's DPI, which GTK 3 takes in place of
  `Xft/DPI` for its text.

GTK draws some things at fixed pixel sizes (the icons of Settings, toolbar
icons, scrollbars, borders), which it scales only by a whole number. From 1.5
times 280 dpi on (420 dpi), `trixie-scale` sets Xfce's Window Scaling to the
nearest whole number and divides every size given in GTK's pixels by it: on
a 450-dpi phone GTK scales by 2, the DPI is 129 for GTK (text as at 257)
and 258 for Qt, the panel
54 (108 pixels on the screen), and the title bar, drawn in the screen's
pixels, 108 too. Only what GTK cannot scale otherwise comes out larger than in
proportion: 2 instead of 1.6.

For every setting `trixie-scale` keeps its size at 280 dpi
(`~/.config/trixie/scale.json`), so scaling to another density and back
gives the same values. A setting the user changed since it was last written
becomes the new size, in proportion. The X server itself stays at 96 DPI
whatever the client reports, so the scale has to come from the desktop's
settings.

A session on another computer, through an RDP client there, is scaled as a
desktop at 96 dpi: 0.8 of the image's sizes (224 dpi by its measure, with
the session's short side for the width), Android's font size left out.
xrdp passes neither the client's density nor its display scaling to the
session. `trixie-scale-inputs` tells the two from the session's client, the
one connected to xrdp's port now: the phone itself (127.0.0.1) or another
address. While both are connected, as for a moment when a session moves, the
screen's size tells. A session can move between the phone and a computer
without a new login, as xrdp hands a user's session to the next client;
`/usr/local/bin/trixie-screen-fit` then runs `trixie-scale --live` when the
inputs differ. It looks when the screen's size changes and each time a
client takes the session (xrdp runs `/etc/xrdp/reconnectwm.sh`, which sets
`_TRIXIE_CLIENT` on the root window), once only one client is connected: a
computer's screen can have the size of the phone's, or its width. In a running session Xfce's
settings are in xfconfd, so they are read and set through `xfconf-query`,
and Xfce, xfwm4, GTK and Qt programs follow at once; Window Scaling in a
program already open follows when it starts again. `QT_SCALE_FACTOR` or
`QT_FONT_DPI` would hold a Qt program at one scale: `/usr/local/bin/qterminal`,
`qt6ct` and `x-terminal-emulator` are links to `/usr/local/bin/trixie-qt`,
which starts the program in `/usr/bin` without them.

Windows and the menu fill the screen, as on a phone, and follow it when the
device turns. `startwm.sh` starts `devilspie2` (only when the user runs none
already: each copy would act on every new window), whose rule in
`~/.config/devilspie2` (from `etc/skel/.config/devilspie2`) maximizes every
normal window but Chromium's and Settings'. About Xfce is not in the menu
(`etc/xdg/menus/xfce-applications.menu`). The menu and the panel menu's
favourites end with Back to Trixie.apk, which runs `xrdp-dis`: it closes the RDP
connection and leaves the session running, so the next connection finds it
as it was. Log Out, after it, ends the session; the menu has no other button
to log out, only Settings' at its bottom right (`show-command-logoutuser`
off in the panel's settings in `/etc/skel`). Back to Trixie.apk's launcher is
`usr/local/share/applications/trixie-disconnect.desktop`; Log Out's is
xfce4-session's, with the image's copy in `usr/local/share/applications`
(that folder comes first in `XDG_DATA_DIRS`) for its icon. The icons,
`trixie-logout` (red) and `trixie-disconnect` (yellow), are the icon theme's
`xfsm-logout` in those colours, in
`usr/local/share/icons/hicolor/scalable/apps`. Settings opens as a dialog,
which `fit_dialogs.lua` has `/usr/local/bin/trixie-fit-dialog` maximize, as it
does a dialog to open or save a file and any dialog larger than the screen,
so Settings fills the screen from the top as programs do, whatever size it
had when it was last closed. A dialog whose smallest size is wider or taller
than the screen cannot be maximized; it is made as high as the screen, or
as high as it goes, at its smallest width, centred, with its title bar at
the top. The rule `fit_dialogs.lua` has
`/usr/local/bin/trixie-place-window` place every other small dialog, as a
font chooser or Thunar's Rename, with `--raised`: at its own size, centred across the
screen with its title bar at the top, as a maximized window's, so
it stays clear of Android's keyboard (Xfce's window manager centres a dialog
on its window, which fills the screen). The rule moves the dialog itself as
it opens. A GTK 3 program's dialog is not drawn until then, so it is not
seen in the middle of the screen first: `libtrixie-dialogs.so`, a GTK module
the session names in `GTK_MODULES` (`contrib/dialogs`; `sudo` keeps it, so a
program that runs as root, as Synaptic, loads it too), has it transparent
before it is shown, and the rule has it drawn again once it has moved it
(`trixie-fit-dialog`, once it has maximized it).

Xfce's window manager ignores a request to maximize a window that is higher at
its smallest than the desktop is at that moment, and Android's keyboard makes
the desktop lower. An Android app's window (at least 540 pixels high), started
from the menu with the keyboard open, so opened small.
`/usr/local/bin/trixie-fit-window`, which `trixie-screen-fit` runs for each new
window and again as the keyboard goes, maximizes such a window once it fits.

A window taken out of being maximized stays so when the device is turned,
and turns on its own centre: `/usr/local/bin/trixie-turn-windows`, which
`trixie-screen-fit` runs, moves it to where it was on the glass, at the size
it had, so two windows one above the other upright are side by side with the
device on its side, and an Android app's window keeps its display. A window
that does not fit the turned desktop takes its height for its width
(810x1622 becomes 1622x810), and one that would reach out of the desktop is
moved back in. It notes the windows' places as they change, since the window
manager has moved them by the time the screen has its new size, and asks
Android which way the device turned (`/usr/local/sbin/trixie-android-rotation`,
as root through `/etc/sudoers.d/trixie-rotation`); a screen that changes size
without a turn, as when the session moves to another computer, moves nothing.
Maximized and full-screen windows, Chromium, Volume Control and a window too
large to maximize keep their own fitting.

The app uses only touches on the desktop's picture: one that starts on the
glass around it, as beside the camera, does nothing, and a drag that goes
there stays where it left the picture.

A window in full screen covers the panel, but not the app's menu button over
it, the triceratops, which still opens the menu. `trixie-text-focus` tells the
app when such a window is in front ("fullscreen 1"), and the button is then
the icon's outline alone, without its dark background; over the open menu it
is filled again.

A finger on a title bar drags the window, and elsewhere scrolls, so
`trixie-text-focus` tells the app where title bars are: the window manager's,
an Android app's window's own, and a GTK program's header bar, as gedit's,
which is as high as the panel at the top of a window that names the shadow
it draws (`_GTK_FRAME_EXTENTS`). Chromium's row of tabs is not one.

A maximized window whose title bar a finger drags leaves maximize as the
window manager has it for a mouse: at the size it had before it was
maximized, under the finger. Dragged to the left or right edge of the screen
it fills that half, and at the top it is maximized; an Android app's window
too, which the window manager moves by the title bar the window draws. Two
windows that each fill a half keep their halves when the device is turned
(`trixie-text-focus`).

The app asks where title bars are as a finger goes down, and a finger that
moves off at once is neither scrolling nor dragging until the answer has
come (a quarter of a second at most). While a finger is down the keyboard
stays open, though the text loses the focus for as long as a window is
dragged, and a window fitted above the keyboard keeps the place it is
dragged to.

A dragged window sticks to the desktop's edges, the panel's and other
windows', but only right at them, within a tenth of the panel's height
(`trixie-screen-fit` sets the window manager's `snap_width` and
`snap_to_windows`, when the session starts and when the panel's size
changes): the window manager pulls a window ahead of the finger by that much.

The menu's Chromium entries run
`/usr/local/bin/chromium-fs` (and `chromium-mfs`, with a phone's user agent), which maximizes its window when it can be: when it has the window manager's
title bar (see "Look") and its smallest width fits the screen, which on
the phones it does upright too. A Chromium window that cannot be maximized
on a screen narrower than its smallest window, or that draws its own title
bar, is moved and sized instead from the top of the screen to
the bottom, centred where it is wider than the screen, with the shadow
Chromium draws left outside. Under a panel at the top of the screen the
window starts lower, by what the panel is higher than Chromium's row of
tabs (40 pixels at a scale of 1, times GTK's scale and Xft's DPI/96), so
that the row of tabs ends where the panel does and the panel does not cover
the address bar. `/usr/local/bin/trixie-screen-fit`, started with
the session (`etc/xdg/autostart/trixie-screen-fit.desktop`), keeps the
Whisker menu at its largest visible size, the desktop's work area, and sets
it back when the menu is resized; when the screen changes it fits the menu
and Chromium's windows (`chromium-fs --fit`) to it again. Whisker takes a
new size only as the menu opens, so a menu open when the screen's size
changes, as when the device turns, is closed; it opens at the new size. The work area also
changes while Android's keyboard is open (below): only the menu follows
that, not Chromium's windows and dialogs, which follow the screen's size.
Chromium shows pages at 100%, with its font size "Large" and its theme
"Classic" (Settings, Appearance), and has no AI Mode button in its address
bar, of which it covered more than half on a phone held upright, and no home
button, which Debian's settings turn on, and a new tab with a nearly
black background, for every user and however it is started.
Chromium has no flag and no policy for these, only a profile's settings,
which it reads as it starts. So `/usr/local/bin/trixie-chromium-defaults`
writes them in the `Preferences` of the user's profiles before Chromium
starts: Chromium's start script reads `/etc/chromium.d/trixie-defaults`,
which runs it for whoever starts Chromium (the app brings both at every
start). It writes nothing while that user's Chromium runs, and marks in the
profile what it set (`trixie.font_size`, `trixie.theme`,
`trixie.ai_mode_button`, `trixie.home_button`, `trixie.new_tab`):

- the font size once in a profile, where none was chosen, so that one the
  user chooses later is kept, "Medium" too, and a size an earlier version
  set follows this one;
- the theme once in a profile, so that "GTK", chosen later, is kept;
- the AI Mode button off once in a profile: turned on later ("Always show AI
  Mode" in the address bar's right-click menu), it stays;
- the home button off once in a profile: turned on later (Settings,
  Appearance), it stays;
- the new tab's background nearly black (`#111111`) once in a profile, where
  the user has chosen none: a plain `background.jpg` in the profile and
  `ntp.custom_background_local_to_device`, as "Upload an image" on the new tab
  sets them. Another one chosen later, or none, is kept. With
  `--enable-low-end-device-mode` (`default-flags`) parts of a page have 16
  shades of each color: the theme's own `#1d1d20` became `#111122` in them and
  showed as blocks, while `#111111` is the same everywhere;
- the page zoom back to 100% where it is still the 150% an earlier version
  set for Chromium (Mobile). A zoom the user chose, for every page or for
  one site, is kept.

A profile's first start is different: Chromium makes the profile from
`/etc/chromium/master_preferences`, over what was written. So
`trixie-chromium-defaults --system`, which `/etc/trixie/local` runs at every
start of the container, sets the font size, the theme, the buttons and the background there too, as
`to-initd.sh` does in a new image. An entry opened while Chromium already
runs opens a window in the running Chromium, with the settings it started
with.

The right-click menu of Chromium's address bar is as wide as its longest
name, "Manage search engines and site search", and covered more than half of
a phone's screen. No flag and no policy changes what is in it. So
`/usr/local/bin/trixie-chromium-menu` gives three of its names shorter ones in
every language of Chromium's (`/usr/lib/chromium/locales/*.pak`; all but
English are in Debian's `chromium-l10n`): "Search engines", "Go to …" and
"Search for …". Chromium has those in other places, so each language's are its
own translations. A text has one number in all languages, and another in the
next version: the tool finds the numbers by the English texts, and leaves a
name alone that it does not find or that would not get shorter. `/etc/trixie/local` runs it at the container's start, and
`/etc/apt/apt.conf.d/90trixie-chromium-menu` as apt ends, so after an update
of Chromium too. `dpkg --verify chromium-common
chromium-l10n` lists the files.

Debian's newer 32-bit Chromium is a program and some 480 libraries of its own (a
"component build"), and the dynamic linker looks up 460,000 names at each
start, 15 to 21 seconds of a phone's processor before Chromium does
anything. `/usr/local/bin/trixie-chromium-link`, which the app brings to a
32-bit container, does the part that always has the same result once: it
writes the places of what only one library defines into that library, and
sorts the program's list of libraries so that those most names are found in
come first. Each name is still found in the library it was found in before,
no code and no file's size changes, and a file is replaced in one step.
`/etc/trixie/local` runs it at the container's start, and
`/etc/apt/apt.conf.d/90trixie-chromium-link` as apt ends, so after an update
of Chromium too; it does nothing where it has done this version
(`/var/lib/trixie/chromium-link`). `dpkg --verify chromium chromium-common`
lists the files it changed; `apt reinstall chromium chromium-common` brings
Debian's back, until the tool runs again as apt ends. The arm64 Chromium is
one program, and so is the 32-bit 150 the image has: they need none of this, and
the tool leaves them alone. `tools/chromium-link/main.go` is its
source.

The tool does one more thing, to any 32-bit Chromium on a 64-bit kernel: a
Chromium that has to crash ends itself with a breakpoint instruction, which
the kernel of some devices (Linux 3.14 on a G-Box) does not know from a 32-bit
program and goes down with, the whole device until its power is pulled. The
tool makes the 239,404 of them in Chromium 150 the undefined instruction that
follows each, which ends Chromium alone. One byte changes for each, once per
version (`/var/lib/trixie/chromium-traps`); `tools/chromium-link/traps.go` says
more.

Android's keyboard opens by itself when text is to be typed. Started with
the session (`etc/xdg/autostart/trixie-text-focus.desktop`),
`/usr/local/bin/trixie-text-focus` follows the keyboard focus
through the desktop's accessibility bus: while a text field, a document or a
terminal has the focus it sends the app's desktop client, on
127.0.0.1:4712, the place of the text cursor, and when the focus goes to
something that takes no text it says so. The client then opens Android's
keyboard, with its row of extra keys, and scrolls the desktop to keep the
cursor above them, and closes them again if it opened them. A tap inside the
text field that has the focus opens it too, as in Android: in a field whose
keyboard was closed, and in the panel and its plugins, whose text fields do
not open it by taking the focus, as the Whisker menu puts the focus in its
search field whenever it opens, and in Settings' search field and the text
editor's (gedit's) document, where those programs put the focus as they open
(Settings at "All Settings" too; `TAP_ONLY_APPS` in the script). While the keyboard is open the client
sends back how much of the desktop it leaves in view; the script writes the
height the Whisker menu may then have to
`$XDG_RUNTIME_DIR/trixie-keyboard-room` and sets the menu's height to it
through xfconfd's D-Bus interface, as `trixie-screen-fit --menu` would,
without starting a program: from under the panel to the keyboard, all
of it in view, its foot (the user's name and its buttons) just above the
keyboard. The menu always opens right under the panel, whose row is the
title bar of the window in front and stays in view, with the windows'
buttons and the app's own menu button: the menu is as high as the screen
is under the panel, Whisker opens it below its button where it fits
there, and the script moves a menu that Whisker put elsewhere, as one of a
size from before, back under the panel before it is shown (it
keeps the menu invisible until then, through the window's
`_NET_WM_WINDOW_OPACITY`, which Xfce's compositor applies). The menu opens
with no keyboard. A tap in its search field opens the keyboard, and the
open menu takes its new height where it is, once the keyboard's height has
settled: Whisker takes a new size only as it opens, so the script writes
the size on the root window (`_TRIXIE_MENU_SIZE`, in the screen's pixels)
and `libtrixie-dialogs.so`, in the menu's process, sets the window's size
as Whisker itself does. When the keyboard is dismissed the menu stays and
gets its whole height back (Android dismisses the keyboard at Home, which
opens the menu). When the menu closes, as something is started from it or
at Back, a keyboard that opened while it was open closes with it. Only
where the library does not answer within 400 ms is the menu closed and
opened again for its size. Programs open the keyboard
without moving the desktop: the window in front, a normal window or a
dialog, ends above the keyboard instead, as the menu does, and gets its
size back when the keyboard closes (as it starts to slide away, on Android 11
and newer) or another window comes to the front. No window changes size
while the keyboard is on its way up: it is fitted once, when the keyboard
has stopped and the client has told its room. A window that comes to the
front and takes no text keeps its size while the keyboard closes for it,
and one that went to the back with the keyboard keeps the size it had above
it until the keyboard is back. A maximized window stays
maximized: the script keeps the keyboard's height at the foot of the
desktop with a window of its own behind the keyboard, a one-pixel dock with
`_NET_WM_STRUT` as a panel at the bottom would have, and Xfce's window
manager ends every maximized window above it, in place. The height kept is
a whole number of GTK's pixels (even, where GTK scales by 2): GTK 4 draws a
window of any other height a pixel too high, which cut off the top of its
header bar. Taken out of being
maximized instead, a window with its own title bar, such as gedit's, drew
itself for a frame or two a shadow's width away, and its top jumped. Other
windows are moved and sized above the keyboard;
windows behind them keep their size. What is fitted then is what is seen of the
window: GTK programs with their own title bar, such as gedit, and Chromium
draw a shadow around their window once it is no longer maximized
(`_GTK_FRAME_EXTENTS`), which the script places off the screen and behind
the keyboard. The shadow shows only after the window stops being maximized,
so the script keeps each program's in `~/.cache/trixie/window-shadows` and
places its window with it in one move; a GTK program not seen yet gets the
last GTK one's, as the theme draws them alike. qterminal shows its terminal to the bus as
a bare "filler", which the script counts as taking text. The
menu gets its full size back when the keyboard closes. GTK programs
report the focus by themselves; `startwm.sh` sets `QT_ACCESSIBILITY=1` and
`QT_LINUX_ACCESSIBILITY_ALWAYS_ON=1` so Qt ones do too. Chromium reports it
only with its accessibility on, which
`etc/chromium.d/trixie-keyboard` turns on for form fields. Only one copy runs per user: a second one exits at once. With
`TRIXIE_TEXT_FOCUS_LOG=FILE` in its environment the script writes what it
sees and sends to FILE.

`/etc/trixie/local` opens the desktop at every start of the container, once
every service has started and before Pi-hole's status is shown (at a new
container's first start after Pi-hole's update), unless the start says otherwise: a start at
Android's boot (App settings' Automatic start) runs `cli.sh start -d`, which
`trixie-init` gets as `DESKTOP`. `open` (the default, and the boot's with
Desktop and Trixie.apk Launcher) opens it; `warm` starts the desktop's session
with no client and opens nothing; `none` (Server) does neither. To open it, it waits until xrdp
listens on port 3390 (where `trixie-xrdp` has it take the app's client,
from 127.0.0.1 and without encryption; five seconds at most) and starts the app's
`DesktopActivity`, which opens the desktop in the app's own RDP client. The
desktop's session is up by then: the app's
`trixie-init` starts xrdp, and the logins and sound its session uses
(`android-systemd-logind`, `android-pulseaudio`), right after the system bus
and before the other services, and starts the desktop user's session with no
client (`xrdp-sesrun`), so its X server and Xfce start while the database,
Nextcloud and Pi-hole do. xrdp-sesman learns that the X server is ready
from `/usr/local/sbin/trixie-waitforx`, which looks every 50 ms; xrdp's own
waitforx, which looks once a second, is moved aside by `/etc/trixie/boot`
(`dpkg-divert`, to `waitforx.distrib`). The client then joins that session at once (xrdp's
`Policy=Default` gives a user the session they have at the same colour
depth) at its own size. On the OnePlus N200 the panel is up 7 seconds after
initd, and the desktop shows as the app opens it, 13 seconds in. That client logs in by itself as the user with uid 1100: xrdp
asks for no password from 127.0.0.1 (`/usr/local/sbin/android-local`, run by
`etc/pam.d/xrdp-sesman`).

`/etc/trixie/boot` also sets the device up for serving: at every start the
kernel's `vm.swappiness` to 100, so idle memory goes to swap (zram) sooner,
and, once for each time Android starts, through `unchroot`, Android's Wi-Fi settings `wifi_power_save` 0,
`wifi_scan_always_enabled` 0 and `wifi_supplicant_scan_interval` 60, so
Wi-Fi stays awake and Android does not scan in the background. The Wi-Fi
settings stay in Android after the container stops.

It also keeps Android from stopping Trixie.apk to save battery, again
through `unchroot`: the app is put on the battery optimisation whitelist
(`dumpsys deviceidle whitelist`), allowed to run in the background
(`RUN_ANY_IN_BACKGROUND`) and marked active. Doze itself is turned off
(`dumpsys deviceidle disable`, until Android restarts): a device whose
charging is held at a limit counts as on battery, and Doze then cuts off
Android's own networking. Android does not test Wi-Fi for internet access
(`captive_portal_mode` 0, and `captive_portal_detection_enabled` 0 for
Android 5 to 7.0; both stay in Android), so it keeps a network
whose internet link is down and the services go on answering the local
network; it also shows no sign-in page on a network that has one. An
Android too old for one of these commands skips it.

Memory
------

Trixie.apk starts initd with `oom_score_adj` -1000, and every service
inherits it, so the kernel's out-of-memory killer leaves them alone.
`/etc/xrdp/startwm.sh` sets 200 for the desktop session and all it starts: a
desktop program that uses up the memory is stopped before the services and
before Android itself. Keep that line in an image's session script.

Programs that ask for systemd
-----------------------------

While initd runs, the folder `/run/systemd/system` is there, which is how
Debian's tools tell that systemd is the init system. So a package's install
script, `service NAME restart`, `invoke-rc.d` and a script in `/etc/init.d`
all start and stop a service with `systemctl`, through initd, and there is
one copy of it. The container's systemctl answers what they ask: `show` with
`-p` and `--value` (`LoadState`, `CanReload` and a few more), `is-active` for
a target, `-q`, `--now`, `try-restart`, `reload-or-restart`, and it takes
`preset`, `mask` and systemd's other options without doing anything for
them. Nothing in an image should create or remove that folder.

A program that reads the name of process 1 itself, from `/proc/1/comm`, still
finds Android's init.

/run
----

`/run` is empty at every start: Trixie.apk mounts a memory file system on
it, so nothing an image keeps there is seen, and nothing a start leaves
there is kept. After mounting it, the start makes:

- the folders that the image's packages list for `/run` in
  `/usr/lib/tmpfiles.d` and `/etc/tmpfiles.d`, with `systemd-tmpfiles
  --create --prefix=/run`, when the image has that program (Debian's
  `systemd` package has it). The lines marked for a boot are left out, as
  one of them is `/run/nologin`;
- `/run/user/UID`, owned by the user and closed to others, for each user in
  `/etc/passwd` whose home is a folder in `/home`.

A folder in `/run` that neither covers belongs in a `tmpfiles.d` file of the
image, or in the unit that needs it (`ExecStartPre=+/bin/mkdir -p ...`). An
image where `/run` is a link is left as it is.

Package sources
---------------

`etc/apt/sources.list.d/backports.sources` adds Debian's `trixie-backports`,
beside the image's `debian.sources`, and `etc/apt/preferences.d/android`
gives it the same priority as trixie itself (500, not the 100 backports has
by default). So apt takes the newer version of a package, which is the
backports one where there is one: `apt-get install NAME` installs it, and
`apt-get upgrade` moves installed packages to it. Without this, a plain
`apt-get install samba` fails on the image, as trixie's samba needs older
libraries than the ones installed. Debian's security team does not cover
backports packages.

The same file keeps two packages at the version the image has, whatever a
source offers: `shairport-sync` and `pavucontrol`, and the armhf image's own
`libgcrypt20`. To upgrade one of them on
purpose, take its lines out of the file first.

Package upgrades
----------------

An upgrade of a package (`apt-get upgrade`, or unattended-upgrades if someone
installs it) leaves the image's changes in place:

- `etc/apt/apt.conf.d/90trixie-keep-settings` has dpkg keep every settings
  file the image changed (`xrdp.ini`, `sshd_config`, the PAM files and the
  others) without asking.
- Two files of packages that the image replaces are diverted
  (`dpkg-divert --list`): `/usr/bin/deb-systemd-helper` and
  `/usr/share/icons/Adwaita/cursor.theme`; the trixie-init package diverts a
  third, `/usr/bin/systemctl`. dpkg unpacks the package's
  own copy beside each, as `NAME.distrib`. `systemd-sysusers` is systemd's
  own: `to-initd.sh` takes away the diversion that put opensysusers, a
  shell version, in its place.
- The window theme is `/usr/share/themes/Trixie.apk/xfwm4`, a folder no
  package has, and `xfwm4`'s own theme in `/usr/share/themes/Default` is the
  package's. `to-initd.sh` removes the one the images had in
  `/usr/local/share/themes/Default`, sets each user's window theme to
  `Trixie.apk`, and `trixie-scale` scales from there.

The image tool ends with a check, `dpkg -V`: it lists every file of a package
that differs from the package's and is not a settings file, and exits with 1
when there is one. Such a file would be replaced by the package's next
upgrade; divert it, or move the change to `/usr/local` or `/etc`.

Nothing upgrades by itself: unattended-upgrades is not installed, and the
units and the cron job that would run apt daily do nothing in the container.
The packages from `trixie-backports` (xrdp, OpenSSH, Samba's libraries) would
need that source added to unattended-upgrades' allowed origins. An upgrade of
a running service's package restarts the service; for xrdp that ends the open
desktop sessions.

Documentation and translations
------------------------------

`etc/dpkg/dpkg.cfg.d/01-trixie-nodoc` keeps documentation and translations
out of the image: dpkg leaves out `/usr/share/doc` (but for each package's
`copyright`), `/usr/share/man`, `/usr/share/info`, `/usr/share/help`,
`/usr/share/gtk-doc` and `/usr/share/locale` (but for glibc's
`locale.alias`) when it installs or upgrades a package. Programs show English. `to-initd.sh`
removes the documentation there already, about 40 MB, and the translations,
about 258 MB. Without the rule an upgrade brings it all back.

What the image must not have
----------------------------

- Links in `/etc/rc?.d` that the image depends on: nothing runs them. The
  ones a package installs do no harm.
- Another systemctl in `/usr/sbin` or `/usr/bin`, or one that a script
  copies there.
- cron `@reboot` lines that keep a service running: write a unit with
  `Restart=always`.

Writing a unit for initd
------------------------

initd runs `.service` units and understands the common directives, among
them `User=` (with all of the user's groups), `AmbientCapabilities=`, the
`-`, `+` and `!` command prefixes, lines continued with a backslash,
`Requires=`, `Restart=` (`always`, `on-success`, `on-failure`,
`on-abnormal`, `on-abort`; a service that was stopped stays stopped), and
`Type=` `simple`, `exec`, `forking` (with `PIDFile=`), `oneshot`, `notify`
and `dbus`. A unit file that is a link to one of another name is an alias of
that unit, as Debian's `mysql.service` and `mysqld.service` are of
`mariadb.service`: `systemctl restart mysqld` restarts MariaDB. Enabling a
unit also makes the links its `Alias=` lines name, as systemd does, so
enabling `redis-server` gives `redis.service`. A command line's variables are
put in as systemd puts them in: `${NAME}` anywhere in a word, `$NAME` only
as a word of its own, `$$` for a `$`; any other `$`, as in a script given to
`sh -c`, is left to the shell. `systemctl preset`, which Debian's package
scripts run when a package is installed, enables a unit unless a file in
`/etc/systemd/system-preset` or `/usr/lib/systemd/system-preset` says
otherwise, as systemd does, so a newly installed package's service starts
with the container. What differs from systemd:

- A socket unit is used only by the service that requires it, or when it is
  linked in `/etc/systemd/system/sockets.target.wants`. Its service starts
  with the other services and is handed the socket; it is not started by
  the first connection.
- Timers, targets and paths do not exist, and `After=` alone orders
  nothing: a service that needs another names it in `Requires=`. A start
  (`systemd-services`) starts the enabled services by name, each after the
  ones it requires, by their own names or an alias of them
  (`Requires=redis.service` puts `redis-server` first).
- A stop signals the service's process group, so a service whose children
  call `setsid` needs an `ExecStop=` that ends them.
- A `forking` service without `PIDFile=` (Debian's postfix) is active once
  the program that was started has exited, and has no main process: initd
  stops it with its `ExecStop=` and does not notice when its daemon ends.
- Every command of a unit gets an `INVOCATION_ID` in its environment, as
  under systemd; it is a new one for each command.
- A `notify` service's main process is the one initd started, as long as
  it runs, unless `PIDFile=` names another; a process of its group takes
  its place only once it has exited.
- Sandboxing and resource limits (`ProtectSystem=`, `MemoryMax=` and the
  like) are read and ignored.
