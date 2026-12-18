#!/usr/bin/env python3
"""make-deb.py VERSION ARCH PROGRAMS DEB BUILD

Writes DEB, the trixie-init package for ARCH (arm64 or armhf), from files/
and package/ here and from initd and systemctl in the folder PROGRAMS, and
BUILD, "VERSION SUM", with a sum of the package's contents (build.sh).

The same contents always make the same file: the times are fixed, and
nothing in it is compressed, as the APK it goes in is.
"""
import hashlib
import io
import os
import sys
import tarfile

HERE = os.path.dirname(os.path.abspath(__file__))
TIME = 1767225600  # 2026-01-01, of every file

LIBEXEC = "usr/libexec/trixie-init/"
UNITS = "usr/lib/systemd/system/"

# (path in the container, mode, file here or "PROGRAMS/name")
FILES = [
    ("usr/sbin/initd", 0o755, "PROGRAMS/initd"),
    # systemd's own is diverted (package/preinst)
    ("usr/bin/systemctl", 0o755, "PROGRAMS/systemctl"),
    ("usr/sbin/trixie-init", 0o755, "files/trixie-init"),
    ("usr/bin/systemd-services", 0o755, "files/systemd-services"),
    (LIBEXEC + "android-systemd-dbus", 0o755, "files/android-systemd-dbus"),
    (LIBEXEC + "trixie-journal-setup", 0o755, "files/trixie-journal-setup"),
    (LIBEXEC + "sysv", 0o755, "files/sysv"),
    (UNITS + "android-systemd-dbus.service", 0o644, "files/android-systemd-dbus.service"),
    (UNITS + "android-systemd-logind.service", 0o644, "files/android-systemd-logind.service"),
    # The systemd package has a unit of this name, before which a link in
    # /etc/systemd/system to this one stands (package/postinst).
    ("usr/share/trixie-init/systemd-journald.service", 0o644, "files/systemd-journald.service"),
    ("usr/lib/systemd/journald.conf.d/50-trixie-init.conf", 0o644, "files/journald.conf"),
    ("usr/lib/systemd/logind.conf.d/50-trixie-init.conf", 0o644, "files/logind.conf"),
    ("usr/share/dbus-1/system.d/trixie-init.conf", 0o644, "files/dbus.conf"),
    ("usr/share/doc/trixie-init/copyright", 0o644, "package/copyright"),
]

LINKS = [("usr/sbin/" + name, "../libexec/trixie-init/sysv")
         for name in ("halt", "poweroff", "reboot", "runlevel", "shutdown", "telinit")]
# What programs go by that ask which init system this is, as systemd-sysv's.
LINKS.append(("usr/sbin/init", "../lib/systemd/systemd"))

SCRIPTS = ("preinst", "postinst", "prerm", "postrm")


def read(name, programs):
    if name.startswith("PROGRAMS/"):
        path = os.path.join(programs, name.split("/", 1)[1])
    else:
        path = os.path.join(HERE, name)
    with open(path, "rb") as file:
        return file.read()


def entry(name, kind, mode):
    info = tarfile.TarInfo("./" + name)
    info.type = kind
    info.mode = mode
    info.mtime = TIME
    info.uname = info.gname = "root"
    return info


def archive(files, links):
    """A tar of files {path: (mode, data)} and links {path: target}, with
    the folders they are in."""
    folders = set()
    for path in list(files) + list(links):
        while "/" in path:
            path = path.rsplit("/", 1)[0]
            folders.add(path)
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w", format=tarfile.GNU_FORMAT) as tar:
        tar.addfile(entry("", tarfile.DIRTYPE, 0o755))
        for path in sorted(folders | set(files) | set(links)):
            if path in files:
                mode, data = files[path]
                info = entry(path, tarfile.REGTYPE, mode)
                info.size = len(data)
                tar.addfile(info, io.BytesIO(data))
            elif path in links:
                info = entry(path, tarfile.SYMTYPE, 0o777)
                info.linkname = links[path]
                tar.addfile(info)
            else:
                tar.addfile(entry(path, tarfile.DIRTYPE, 0o755))
    return out.getvalue()


def member(name, data):
    """One file of an ar archive, which a Debian package is."""
    head = "%-16s%-12d%-6d%-6d%-8s%-10d`\n" % (name, TIME, 0, 0, "100644", len(data))
    return head.encode() + data + (b"\n" if len(data) % 2 else b"")


def main():
    version, arch, programs, deb, build = sys.argv[1:]
    files = {path: (mode, read(name, programs)) for path, mode, name in FILES}
    links = dict(LINKS)
    control = read("package/control", programs).decode()
    scripts = {name: (0o755, read("package/" + name, programs)) for name in SCRIPTS}

    total = hashlib.sha256()
    for part in (archive(files, links), archive(scripts, {}), control.encode()):
        total.update(part)
    stamp = "%s %s\n" % (version, total.hexdigest()[:16])
    files["usr/share/trixie-init/build"] = (0o644, stamp.encode())

    size = sum((len(data) + 1023) // 1024 for _, data in files.values())
    control = control.replace("@VERSION@", version).replace("@ARCH@", arch).replace("@SIZE@", str(size))
    sums = "".join("%s  %s\n" % (hashlib.md5(data).hexdigest(), path)
                   for path, (_, data) in sorted(files.items()))
    scripts["control"] = (0o644, control.encode())
    scripts["md5sums"] = (0o644, sums.encode())

    with open(deb, "wb") as file:
        file.write(b"!<arch>\n")
        file.write(member("debian-binary", b"2.0\n"))
        file.write(member("control.tar", archive(scripts, {})))
        file.write(member("data.tar", archive(files, links)))
    with open(build, "w") as file:
        file.write(stamp)


if __name__ == "__main__":
    main()
