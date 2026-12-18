trixie-init: the container's init system as a Debian package
============================================================

`trixie-init` takes the place of Debian's `systemd-sysv`, the small package
that makes systemd the init system. It brings initd, which runs the packages'
systemd units, and everything that lets programs take it for systemd.
Debian's `systemd` package stays installed and gets Debian's updates: its
journal, login manager, `systemd-sysusers`, `systemd-tmpfiles` and
`systemd-run` are the ones in use.

| In the package | What it is |
| --- | --- |
| `/usr/sbin/initd`, `/usr/bin/systemctl` | initd and its systemctl. systemd's systemctl is diverted to `/usr/bin/systemctl.distrib`, and stays there when systemd is upgraded |
| `/usr/sbin/trixie-init`, `/usr/bin/systemd-services` | start and stop the container's services |
| `/usr/libexec/trixie-init/` | `android-systemd-dbus`, `trixie-journal-setup`, and `sysv`, which is `halt`, `poweroff`, `reboot`, `shutdown`, `telinit` and `runlevel` |
| `/usr/lib/systemd/system/` | `android-systemd-dbus.service`, `android-systemd-logind.service` |
| `/usr/share/trixie-init/systemd-journald.service` | the journal's unit, linked from `/etc/systemd/system`, where it stands before systemd's own |
| `/usr/lib/systemd/{journald,logind}.conf.d/`, `/usr/share/dbus-1/system.d/` | settings, which a file in `/etc` overrides |

Not in it: the libraries `/etc/ld.so.preload` lists on old kernels
(`libtrixie-statx.so`, `libtrixie-pidfd.so`), the `ps` in `/usr/local/bin`
and `trixie-power`, which the app puts in the container by itself.

Building
--------

    contrib/trixie-init/build.sh

It needs git, Go and Python 3, and no Debian tools: `make-deb.py` writes the
package. `contrib/build-all.sh` runs it, and the app's build takes the two
packages from `app/src/main/assets/env/include/init/files`. `files/` holds
what goes in the package, `package/` its description and the scripts dpkg
runs. A build of the same source makes the same file.

Raise `VERSION` in `build.sh` for a release that changes the package. While
developing it can stay: the app also compares a sum of the contents.

How it gets in the container
----------------------------

The app installs it with the container's own dpkg as it starts the container,
before anything runs (`init_package` in
`app/src/main/assets/env/include/init/deploy.sh`), when the container has
none, or one with other contents. A package of a higher version stays. What
dpkg printed is shown, and kept in `trixie-init.log` in the app's files, when
it fails. A container with a working package then starts with that one, and
the next start tries again; one with none does not start.

dpkg removes `systemd-sysv` in its favour. In a container from before the
package, the files the app and the image had for this are removed, with the
image's settings files where nobody changed them. A service of these that
was disabled stays disabled.

By hand it is the same, as root in the container:

    dpkg -i trixie-init.deb

apt does not take the protected package `systemd-sysv` away by itself, and
has to be told:

    apt install --allow-remove-essential ./trixie-init.deb systemd-sysv-

`trixie-init` cannot be removed while initd runs. With the container stopped,
from a shell in it, `apt install --allow-remove-essential systemd-sysv
trixie-init-` gives Debian's init system back, until the app next starts the
container.

Known limits
------------

initd's `systemctl` can enable a unit only while initd runs. A package that
is installed with the container stopped is left with its service disabled
(`deb-systemd-helper` asks `systemctl preset`). `trixie-init` links its own
units by itself for that reason.
