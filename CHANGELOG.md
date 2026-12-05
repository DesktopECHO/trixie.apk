# Changelog

## [1.2.1] - 2026-12-04

### Added
- "Battery protection", the first of the app's settings under Application: the maximum charge, 20 to 100%, 60 by default; 100 turns it off. While the app runs, charging pauses at that level and resumes 10% lower, so a device left on its charger is not held at 100%, which wears the battery and makes it swell. Above the level (a device that was at 100%) the device runs on its battery down to it, then on the charger alone where the charger driver allows that. It finds the device's charging switch from the list of Advanced Charging Controller (ACC, by VR25, GPL-3.0), trying each while the charger is in and putting back what does not stop charging or what the device undoes by itself, and keeps the one that works, writing it again should the device put it back. Charging also pauses above 50 °C, and never pauses below 5%. When the app closes the battery charges again. The setting is grey on a device without a battery.
- xrdp-sesman and xrdp are the first services to start at every container start, so the desktop can be opened sooner. The desktop session is still started ahead (with no client) only when "Open the desktop when the container starts" is ticked; it then waits for the login and sound services, which start right after D-Bus.
- With "Open the desktop when the container starts" ticked, a desktop session is kept ready: one is started ahead after Log Out, and when the app comes to the front with none running, as well as at a container start. Opening the desktop then joins it, and the Whisker menu is up about 4 to 5 seconds after the desktop is opened, instead of about 14 (Fire HD 8). A session started after Log Out or from the app's front needs Android to have 400 MB of memory available besides, as an idle session takes 150 to 250 MB. It starts at the size the app will ask for (the size the app last asked for with the screen turned as it is now, or else the screen's own size), so the wallpaper and the panel are not laid out again as the app joins.
- The desktop session's own helpers (the keyboard and menu helper, the screen's scaling) start as soon as the session's bus does, before Xfce's programs, instead of with the other autostart programs after them. The first Whisker menu of a login opens as soon as the panel and the app are ready, instead of on a check every few seconds: at a new login, about 12 seconds after the desktop is opened instead of 14 (Fire HD 8).
- The desktop's button starts at the size it had last (the panel's height), instead of its own size until the desktop tells the panel's height.
- At a new login the app's button stays out of sight until the desktop's panel is on the screen (the session's helper tells the app), for 10 seconds at most; on a return to a session that runs, it shows at once. The app finds out which it is as the desktop opens, so nothing waits for it.
- The Whisker menu opens by itself once as a desktop session starts (a login, or the desktop's first start), once its panel is ready and the app shows the session; not again in that session, also when the desktop's helper starts again. A session started ahead at a container start (no client yet) has it opened when the app joins. It opens at the full size of the app's screen, not the smaller size of that session before the app joined, nor the height above the keyboard that a session ended with the keyboard open left (Xfce saves it): it waits until the menu has been sized to the screen, and one that stays at another size is opened again. The panel's other plugins start for seconds after the menu's, and the menu closed as one started: it is opened again then, until the panel has stayed as it is for 3 seconds.
- The first time the Whisker menu opens after logging in, it opens like every later time: the app's button sits on the menu's first category, and the menu is not seen while it is laid out and moved. Whisker makes the menu's window only as the menu first opens, and the desktop's helper looked for it every few seconds; it now catches it as it opens.
- The root manager's message ("Shell was granted superuser rights" and the like) shows once while the app runs, not for every start, stop, install and status of the container and every time the desktop comes to the front: those go through the one root shell the app keeps.
- START and STOP on the main screen are both grey while the container is being started, stopped or installed, from the press (or the start the app makes by itself) until the command has ended and the app has looked at the container again. Before, only the button pressed was grey, for 20 seconds.
- The Install dialog has a checkbox, "Start graphical user interface automatically", on by default. It is the setting of the checkbox beside "Desktop" in the menu (whether a start of the container opens the desktop), and is kept when the install is confirmed.
- `nextcloudpi-install` no longer stops at "redis-server.service failed" on phones with an older ARM64 kernel (seen on 4.9). Redis leaves at its start there, most times, over a kernel fault that can spoil what it saves to disk; the installer now has redis start regardless and save nothing to disk, as Nextcloud keeps only a cache and file locks in it.
- While the Whisker menu is open, the desktop no longer moves up and down under the keyboard: the menu stays where it opened.
- The Whisker menu opens in one step. It is kept invisible until Whisker has finished laying it out and it has been moved to the top of the screen, and the app's button goes to the menu's first button as the menu shows, once. Before, the button jumped there while the menu was still invisible, the menu could show a layout it then changed, and on some openings the menu stayed below the panel: the session helper did not always hear that Whisker had moved it.
- The desktop's button is where it was left the next time the desktop opens (the first time, at the left end of the top edge), and the desktop's panel follows it: the panel's row starts under the button, or ends at the button where the screen has no room to its right. The panel's icons stay in a row at every edge. While the button is dragged the panel fades out, and it fades in again where the button is put down.
- The Whisker menu no longer has a "Show Desktop" entry: the app's button closes the menu from the same place.
- On Android 10 and older, Android's status bar no longer comes back over the top of the desktop while the keyboard is open. Where a device does that (seen on Android 7), the desktop's window is made full screen and the keyboard's height is asked of Android's input method service (or read off what the keyboard leaves in view); the app notices it the first time the keyboard opens and keeps it. The row of extra keys comes up with the keyboard every time there, as it no longer goes away when the keyboard is reported gone for a moment while it opens.
- "Display scale" in the app's settings, under Application: the desktop's size as a percentage of the display's own resolution, 25 to 100. Below 100 the container draws fewer pixels and the display enlarges them, for less CPU on a dense screen; what the desktop shows keeps its size. It takes effect when the desktop is next opened.
- Chromium's Memory Saver is on, at Maximum: tabs left in the background give up their memory soonest, leaving more to Android and the desktop. It can be turned off in Chromium's Settings > Performance. The app puts the setting in the container at every start, so existing containers get it too.
- A window too large to maximize (a program whose smallest size is larger than the screen, as on an upright phone) is fitted: the side that fits fills the desktop, the other is as small as the program allows, centred, so it overflows equally on both sides. It is maximized again once the screen fits it, after the device turns.

### Changed
- A new install puts the container in the app's `debian` folder instead of `trixie`. A container already installed stays where it is.
- Install downloads the 1.2.1 images (`trixie.tar.xz`, `trixie32.tar.xz` of this release), with the window theme, Qt style and settings below, and checks them against their SHA-256.
- Install and Configure clear the app's console before they start, so it shows only what that install prints.
- A new container's first start puts the password it shows (RDP, SSH and Pi-hole admin) on Android's clipboard too, marked as sensitive, so Android 13 and newer show it as dots in their notice of the copy.
- A new container's first start updates Pi-hole once every service runs, before the desktop opens, instead of before the services start. It shows "Pi-hole update, this will take a moment..." meanwhile, instead of every line of Pi-hole's updater; those go to `/tmp/p4a.log` in the container.
- The built-in desktop client takes the desktop's picture straight from the container through shared memory, instead of the video stream xrdp encodes: more frames a second for less CPU. A computer that connects through RDP gets xrdp's picture as before, and `touch /etc/nofb` in the container turns the direct picture off.
- A full-screen picture that moves 40 times a second or more is shown 30 times a second while the screen is not touched, for half the CPU; the first touch brings the full rate back.
- Trixie.apk checks that it has root as it opens, before anything else: it prints "Waiting for root..." at each check, every two seconds, and takes no touch until it has it. Then it clears the console and goes on.
- A dialog opens where it stays: a small one, as a font chooser or Thunar's Rename, is no longer seen in the middle of the screen for a moment before it moves up, and one that fills the screen is not seen at its first size.
- Windows have square corners: the top corners of a window that is not maximized were rounded, in the window manager's title bars and in programs that draw their own.
- The Whisker menu is opaque, and the pane with its categories is lighter than the list of programs: the windows behind the menu showed through that pane.
- The desktop's floating toolbar is one button, the app's icon with a small border around it, as high as the desktop's panel: a tap opens or closes the Whisker menu, a long press opens or closes Android's keyboard, and a drag moves the button. The desktop session binds Super+Space to the menu for this. While the app shows the desktop, the panel's own menu button has no icon, as the app's button is the menu's button; with another RDP client the panel's button keeps the icon it had. While the menu is open the button covers the menu's first button (Favorites) exactly, in the colour of the menu's pane of categories with its icon as large as the categories' icons and in line with them, where a tap closes the menu; it goes back to its place as the menu closes. While Android's keyboard is open the button stays above it and above the row of extra keys, and goes back to its place when the keyboard closes. The row of extra keys is a quarter less tall. The handle and the Touch Pointer button are gone.
- The desktop no longer looks washed out after the first key of a physical keyboard: Android drew its pale focus highlight over the whole desktop from then on.
- The Keyboard button can no longer be dragged out of sight on a phone with a camera cutout: it stops at the band the desktop leaves free for the cutout.
- While the desktop is in front, a swipe from the top of the screen no longer pulls Android's quick settings and notifications over it, and no notification slides in over it. A new setting, Lock Home and Recents (off by default), has those do nothing there too. The status bar and navigation bar still slide in for a moment after a swipe from the screen's edge.
- Xfce's Settings window has larger icons, text and headings on every screen, in three columns on a screen on its side and two on an upright one (one on a narrow one), with more room between the items, larger Help, All Settings and Close buttons spread evenly across the window, and a wide scroll bar that stays in view.
- The row of extra keys' ▼ opens its panel of keys (F1 to F12, the arrows and the rest) in the place of Android's keyboard, at the keyboard's height: the panel's four rows are sized so that the row of extra keys stays where it was, and so do the windows and the Whisker menu above it, which stays open. ▲ brings the keyboard back the same way.
- When the device turns with the Whisker menu open, the menu closes unseen under a dimmed desktop and fades in once, at the new screen's full size; with Android's keyboard open, it opens again above the keyboard and fills the room there. Before, it could be seen at the old screen's size or smaller before it was fitted.
- Above Android's keyboard, the Whisker menu reaches 3 pixels behind it, so no desktop shows between them.
- A dialog is placed again when the device turns: one high in the middle of the screen stays there, one too wide for the screen is as narrow as it goes and centred, and one that was maximized before the turn is fitted to the new screen.
- The Whisker menu's entry that leaves the desktop for the app, with the session still running, is "Back to Trixie.apk".

### Fixed
- Stopping the container no longer shows "Release resources ... fail" when a process inside it ended by itself while it was being stopped. It says "fail" only when a process is still running after it was killed, and names that process.
- `apt-forky-upgrade` no longer stops at "The systemd package cannot be upgraded to version 262.2-1" on a kernel without cgroup v2 (before 4.5, seen on the Fire HD 8's 3.18). Forky's libsystemd-shared refuses the upgrade while `/run/systemd/system` is there; initd, not systemd, is process 1 in the container, so the script unpacks that package first with the folder set aside, then upgrades the rest.
- On a kernel without cgroup v2 (before 4.5, such as the Fire HD 8's 3.18), the journal works again after the upgrade to forky. Forky's systemd-journald (262) quit at once with "Failed to acquire cgroup root path", as it reads the root of the control groups from a cgroup v2 line in `/proc/1/cgroup`. A new library in the container, `libtrixie-pidfd.so`, gives systemd's programs that line, from the older control group hierarchy the container mounts there.
- On a kernel older than 5.3, `su -l`, SSH and desktop logins are sessions again after the upgrade to forky (`loginctl`, `XDG_SESSION_ID`): `pam_systemd` failed with "Failed to acquire PID reference on ourselves: Function not implemented", as forky's systemd needs pidfds, which Linux has from 5.3 on. `libtrixie-pidfd.so` gives systemd's code pidfds made of pipes on such a kernel; Trixie.apk lists it in `/etc/ld.so.preload` at every start there, and takes it out on a newer kernel.
- The spare desktop session the app starts ahead is scaled for the Display scale setting: it could start before the app had told the container, scaled for the full screen, with icons twice their size.
- Title bars stay as high as the panel when "Set matching Xfwm4 theme" is turned off in Appearance.
- Image downloads now follow app's version number
- On a phone with its camera cutout hidden, the open Whisker menu is fitted again after the device turns: it waited for the odd screen width the app asked for, and RDP makes the desktop's width even.
- The app's button stays on the open Whisker menu's first button after the device turns or the desktop is zoomed, instead of where that button was before.
- On Android 11 and newer, ▼ no longer closes the Whisker menu: the app told the desktop the keyboard had closed as it slid away, though the panel of keys took its place.
- Opening the desktop while its session is still starting no longer makes a second session, which could show the desktop squashed or at the wrong size. The app waits, at most 8 seconds, until the session's Xfce runs, then joins it.

### Removed
- `fastcompmgr`, a second compositor the image carried and did not use: xfwm4 composites.

## [1.2.0] - 2026-11-25

### Added
- initd, which runs systemd unit files, is the container's init system: `systemctl`, `journalctl` and `loginctl` work as in Debian, and services start in the order their units ask for.
- Trixie.apk has its own Remote Desktop client (FreeRDP 3.33), "Desktop" in the menu, which works on Android 5.0 and newer. A checkbox beside "Desktop" decides whether a start opens the desktop.
- OpenGL in the desktop through the device's GPU (virgl), and Chromium draws pages through it.
- The desktop looks the same on every phone, follows the device as it turns, and scales itself for a computer that connects through RDP, which also gets the sound.
- Android's keyboard opens when a text field gets the focus, and windows and the menu stay above it.
- `nextcloudpi-install` installs NextcloudPi in the container on 32 and 64 bit devices.
- Trixie.apk keeps running in the background (a foreground service), and the image keeps Android's battery optimisation from stopping it, for a device that serves around the clock.

### Changed
- BusyBox, e2fsprogs and curl are built from source, static, for Android 5.0 and newer.
- The desktop's fonts are free ones (Selawik and Cascadia Mono), and one theme covers GTK, Qt and the window manager.
- Chromium comes with uBlock Origin Lite.

### Fixed
- Trixie.apk runs on Android 5 again, and on kernels as old as Linux 3.10.
- Chromium no longer crashes on 32-bit ARM devices, and plays video with fewer dropped frames.
- AirPlay, Pi-hole, MariaDB, PHP-FPM, Samba and NextcloudPi's services start reliably under initd.
- The app's text is translated in full in all twelve languages.

### Removed
- The SysV and run-parts init systems, and the SSH, D-Bus, desktop and graphics components: the image's own units and xrdp take their place.

## [2.6.0] - 2020-02-01
### Changed
- Set target version of SDK to 28 for binary execution in Android Q
- UI refactoring (@Iscle)
- Minimum Android API set to 21

## [2.5.1] - 2019-11-04
### Fixed
- Fixed Arch Linux package management

### Changed
- Changed a format for privileged users to UID:GID

## [2.5.0] - 2019-11-04
### Added
- Added compatibility with Android 10
- Added support for Docker images

### Fixed
- Fixed URL of Ubuntu repository
- Fixed Arch Linux deprecations

### Changed
- Updated built-in busybox to v1.31.1

### Removed
- Removed PRoot support
- Removed installing symlink to /system/bin

## [2.4.1] - 2019-10-20
### Added
- Added power trigger

## [2.4.0] - 2019-08-12
### Added
- Added support Alpine Linux
- Added support for Slackware x86_64
- Added built-in binaries for 64-bit architecture
- Added NET_TRIGGER in the properties dialog

### Changed
- Added executable permission for application directory
- Updated built-in busybox to v1.30.1

### Removed
- End of support for Gentoo

## [2.3.1] - 2019-07-29
### Added
- Added support Debian 10 (buster)

### Fixed
- Fixed problem with network trigger on Android 7+

## [2.3.0] - 2019-03-02
### Changed
- Code refactoring and migrated to AndroidX (issue #1058)

### Fixed
- Fixed start on boot on Android 8.1 (issue #1041)
- Fixed notification channels (issue #1059)
- Fixed Arch Linux bootstrap (issue #1055)

## [2.2.2] - 2018-11-25
### Changed
- Have separate source/target inputs for mounts (issue #1019)
- Replaced by dbus-run-session to dbus-launch

### Fixed
- Fixed problem with running "am" via unchroot (issue #987)
- Fixed problem with color in the list of mount points (issue #1018)

## [2.2.1] - 2018-10-29
### Changed
- Updated built-in busybox to v1.29.3

### Fixed
- Added package zstd for Arch Linux bootstrap

## [2.2.0] - 2018-08-25
### Changed
- All CLI files are moved to the environment directory
- Automatic start of httpd and telnetd after Android reboot
- Automatically change an interpreter in scripts after changing the environment directory
- Updated built-in busybox to v1.29.2
- Improved Arch Linux bootstrap
- The web terminal now opens in the Chrome custom tab (increases API to 15)

### Fixed
- Fixed problem with UID and GID numeration
- Fixed problem with lxpolkit (issue #978)
- Fixed problem with randomly disconnecting web terminal
- Access rules for web terminal by default "A:127.0.0.1 D:*"

## [2.1.1] - 2018-08-20
### Added
- Added support Fedora 28

### Changed
- Improved web terminal

### Removed
- End of support for Fedora 27 and below

### Fixed
- Fixed support Arch Linux i686 (http://mirror.archlinux32.org)
- Fixed problem with initial installation of Arch Linux (issue #986)
- Fixed CentOS bootstrap (issues #972)
- Fixed problem with NSS and systemd (issue #971)
- Fixed problem with unchroot am

## [2.1.0] - 2018-05-07
### Added
- Added support Ubuntu 18.04 LTS (bionic)

### Removed
- Disabled auto changing SELinux mode
- End of support for Android is below version 4.0

## [2.0.7] - 2018-04-25
### Changed
- Improved Gentoo bootstrap

### Fixed
- Fixed problem with seccomp (issue #869)

## [2.0.6] - 2018-02-17
### Added
- Added support for PulseAudio

### Changed
- Improved mount and unmount functions
- Force make a filesystem

## [2.0.5] - 2017-12-23
### Added
- Enabled journal for FS ext3/4, ext2 without journal
- Added an attempt to re-unmount in case of failure
- The e2fsck utility is included in the assembly
- START and STOP buttons in notification
- Show app after five taps on notification in stealth mode

### Fixed
- Fixed problem with running dbus in Fedora
- Fixed issue of creating a FS (mke2fs) when using busybox from system (issue #891)

## [2.0.4] - 2017-11-29
### Added
- Added support Fedora 26 and 27

### Changed
- Updated Arch Linux bootstrap

### Removed
- openSUSE end of support

## [2.0.3] - 2017-10-05
### Added
- Added GNU dd utility (issue #729)
- Added support for arm64 architecture in Gentoo
- Translated into Indonesian (issue #851)

### Fixed
- Fixed problem with set the variable name using the "config" command

## [2.0.2] - 2017-05-10
### Added
- Added file system check (issue #785)
- Added custom target type

### Changed
- Updated Arch Linux bootstrap (+libnghttp2, -xorg-utils)

### Fixed
- Fixed an architecture emulation via binfmt_misc
- Fixed issue of launching Xfce and Mate (issue #807)
- Fixed problem with showing menu button (issue #693)

## [2.0.1] - 2017-01-23
### Added
- Added Fedora 25 (issue #683)

### Changed
- Updated Arch Linux bootstrap (issue #699)

### Fixed
- Fixed Fedora and CentOS bootstrap (issue #646)

## [2.0.0] - 2016-08-17
### Added
- Added support Debian 9 (stretch), Fedora 24 and Ubuntu 16.10 (yakkety)
- Added support for work without root permissions (based on PRoot)
- Added interface for managing from TELNET (based on telnetd)
- Added web interface (based on httpd, websocket.sh and xterm.js)
- Added synchronization of the operating environment with server or other device
- Added function to generate a random password for user (instead changeme)
- Added function to track changes in the network and update the current container
- Added ability to add users to groups aid_ * from the application interface
- Added support for initialization systems run-parts and sysv
- Added an option to keep CPU running to do work while the screen is off
- Added an option to change the delay of start after opening XServer XSDL
- Added stealth mode
- Added ability to send notifications from a container through am
- Added MATE desktop environment
- Added autostart delay
- Created a repository of containers

### Changed
- The application interface is rewritten with Material Design
- Completed transition to the new CLI
- Extended syntax description of mount points, you can now specify to mount /from/dir:/to/dir
- Make an unified container profiles for CLI and the application interface
- Restore Android after closing Xorg session in framebuffer mode

### Removed
- Removed GNOME and KDE desktop environments

## [1.5.6] - 2016-02-16
### Added
- Added support kali-rolling in Kali Linux
- Added target type "Auto" for manual prepare target path
- Added timestamp support to log filename (${TIMESTAMP} variable)
- Added support /dev/net/tun (for OpenVPN)

### Changed
- Automatically switch to root (unchroot)
- Mount root with options "exec,suid,dev"

### Removed
- End of support Debian Squeeze and Kali Moto

### Fixed
- Fixed Arch Linux packages (close #529)

## [1.5.5] - 2015-12-26
### Added
- Added support CentOS
- Open a shell from Android Terminal Emulator
- Translated into Korean

## [1.5.4] - 2015-10-10
### Added
- Added support system BusyBox, a built-in is no longer supported
- Added option to display a time stamp
- Translated into Portuguese

### Changed
- Improved support for framebuffer

### Fixed
- Fixed a problem with user password that contains uppercase letters

## [1.5.3] - 2015-09-11
### Added
- Added an option to change the chroot directory
- Added unchroot script
- Implemented integration with Android
- Implemented integration with XServer XSDL
- Translated into Slovak and French
- Automatically select the language

## [1.5.2] - 2015-08-18
### Added
- Added support Slackware
- Added support Kali Linux 2.0 (sana)
- Added support tar.xz for RootFS installation
- Added support x86_64 (amd64) distributions
- Added export a container as rootfs archive (tgz or tbz2)
- Added ability to change password from GUI
- Added support aarch64 for Arch Linux
- Translated into Vietnamese

### Changed
- Modified update ENV mechanism
- Updated command line interface
- Updated root checker

### Fixed
- Fixed autostart problem

## [1.5.1] - 2015-05-20
### Added
- Added support for installation type in RAM
- Added fix for tty0 (use X options: "-sharevts vt0")
- Added handling for shutdown event
- Added support Ubuntu 15.10 (Wily Werewolf)
- Added support Fedora 22 (armhfp only)
- Added more locales
- Translated into German, Italian, Spanish and Chinese

### Changed
- Updated command "status"
- Updated security groups

## [1.5.0] - 2015-01-10
### Added
- Added support for devices with an Intel architecture
- Added support for cross-architecture installation x86 <-> ARM based on QEMU (binfmt_misc require support in the kernel)
- Added support Ubuntu 15.04 (Vivid Vervet)
- Added suits kali-dev and kali-rolling in Kali Linux
- Added support for third-party BusyBox (required /system/xbin/ash)
- Added support Ubuntu 14.10 (Utopic Unicorn)
- Added support arm64/aarch64 for some distributions

### Changed
- Updated built-in BusyBox to version 1.23.0 (builds with PIE and without PIE)
- Updated trixie shell

### Fixed
- Bugfix "Couldn't find these debs: 0"
- Fixed Gentoo installation problems

## [1.4.8] - 2014-12-09
### Added
- Added support Android 5 (PIE support)
- Added support Fedora 21 (armhfp only)

### Fixed
- Fixed LD_PRELOAD errors

## [1.4.7] - 2014-11-22
### Fixed
- Fixed packages list of Arch Linux (issue #161)
- Fixed error with VNC_ARGS (issue #153)

### Changed
- Added root to the group aid_inet be default (ticket #135)
- Updated openSUSE bootstrap (ticket #154)
- Save and restore SELinux state (ticket #167)

## [1.4.6] - 2014-06-22
### Added
- Added option to disable the built-in shell
- Added sync in framebuffer
- Added ACCESS_SUPERUSER permission

### Changed
- Operating environment by default: /data/data/com.desktopecho.trixie/linux

### Fixed
- Fixed packages list of Arch Linux (issue #136)
- Fixed packages list of openSUSE

## [1.4.5] - 2014-04-21
### Added
- Added support SELinux
- Added support Ubuntu 14.04 (Trusty Tahr)

### Changed
- BusyBox dynamically linked (fixed DNS resolver)

### Fixed
- Fixed X Window System startup
- Fixed dbus configuration

## [1.4.4] - 2014-01-16
### Added 
- Added support Fedora 20 (armhfp)
- Added VNC options

### Fixed
- Fixed broken packages in Arch Linux
- Bug fixes

## [1.4.3] - 2013-10-31
### Added
- Added support Ubuntu 13.10 (Saucy Salamander)
- Added three modes Android UI freeze
- Added autostart dbus in X-server mode and framebuffer
- Added an property "X options" for framebuffer

### Changed
- Change tightvnc to tigervnc in Arch Linux

### Fixed
- Fixed list of packages openSUSE installation

## [1.4.2] - 2013-09-11
### Added
- Added support Debian 8.0 (jessie)
- Added ability to choose components to install

### Changed
- Interface improvements

## [1.4.1] - 2013-06-26
### Added
- Added support for installation from rootfs archives (tgz, tbz2)
- Added custom installation type (install without make new image file and filesystem)

### Changed
- Improved mechanism of disk image file creation (fast re-creation)
- Improved framebuffer support

### Fixed
- Changing font size

## [1.4.0] - 2013-06-17
### Added
- Added function of import/export profiles
- Added support Fedora 19
- Added support Android 2.1 (API 7)

### Changed
- Updated list of packages for openSUSE (armv7hl)
- Improved command line utility trixie
- Automatic detection of screen resolution (for VNC)

## [1.3.9] - 2013-06-12
### Added
- Added support Gentoo (installation requires at least 4 GB of free space)

### Changed
- Limitation of scroll buffer size
- Automatic mount /dev/shm
- Updated debootstrap up to 1.0.48
- Support for multiple input devices in framebuffer mode (in xorg.conf changed lines are marked as #trixie)
- Hide icon in notification bar after you exit the application
- Solved problem with running SSH in Arch Linux
- Updated Arch Linux bootstrap

### Fixed
- Fixed conflict with SSH applications in Android

## [1.3.8]
### Added
- Added support Ubuntu 13.04 Raring Ringtail
- Added option for stop Android UI in framebuffer mode
- Added Wi-Fi lock
- Added support armv5tel architecture for openSUSE (VNC now works)

### Fixed
- Fixed problem with autostart

## [1.3.7]
### Added
- Added support Kali Linux
- Added ability to display GUI through framebuffer

### Fixed
- Fixed list of packages openSUSE installation
- Fixed pacman error "invalid option"

## [1.3.6]
### Added
- Added support Fedora 18
- Added application icon in notification bar

### Changed
- Updated openSUSE bootstrap
- Updated Arch Linux bootstrap

### Fixed
- Dbus error in Arch Linux and Fedora
- Wrong mount mode for /dev/pts

## [1.3.5]
### Added
- Added check superuser permissions (root)

### Changed
- Redesigned interface (include ActionBarSherlock)
- Improved autostart feature
- Automatic update operating environment
- Double tap for select profile

### Fixed
- Fixed incorrect use of default parameters

## [1.3.4]
### Added
- Added command status to trixie script
- Added function startup GNU/Linux when running Android (Settings -> Autostart)
- Added DPI property for VNC

### Changed
- Excluded lost package insserv form openSUSE installation
- Improved algorithm displaying reports

## [1.3.3]
### Added
- Added xorg-fonts-misc package in Arch Linux GUI installation

### Fixed
- Dbus error in Debian/Ubuntu
- Problem with update configuration file after change profile

## [1.3.2]
### Added
- Added support openSUSE installation

### Changed
- Improved Arch Linux mirrors settings
- Updated built-in BusyBox
- Configuration file is updated only when the parameters are updated
- Script trixie can now be run from Android console
- Now can create a symbolic link to trixie in /system/bin (Settings -> Create symlink)
- Notification of need to update the operating environment

### Fixed
- Wrong information size of image file in automatic calculation mode
- Crashes when VNC display not integer number

## [1.3.1]
### Added
- Added support Fedora installation

### Changed
- Improved Arch Linux locale support

## [1.3.0]
### Added
- Added support Arch Linux installation
- Added automatic calculation of image size (90% of free space, but not more than 4095 MB)
- Added subitem desktop environment "Other" (for manual settings)

### Changed
- Interface improvements

## [1.1.9]
### Added
- Added ability to select a desktop environment (TWM, LXDE, XFCE, GNOME, KDE)
- Added support for startup as root
- Added check for reserved usernames
- Added ability to change DNS server

## [1.1.8]
### Added
- Support mounting custom partitions from /dev (e.g. /dev/block/sda1)

### Changed
- Interface improvements

## [1.1.7]
### Added
- Support for architectures ARMv5TE and above
- Added feature mounting custom partitions
- Added feature to run multiple custom scripts

## [1.1.6]
### Added
- Added tracing mode
- Added feature save logs to file

### Fixed
- Fixed error of starting custom script

## [1.1.5]
### Changed
- Updated built-in BusyBox up to v1.21.0

### Fixed
- Fixed conflict with existing BusyBox

## [1.1.4]
### Changed
- Improved WiFi control
- Interface improvements

## [1.1.3]
### Fixed
- Fixed error of updating the operating environment on some devices

## [1.1.2]
### Added
- Added support for ext4 file system

## [1.1.1]
### Fixed
- Fixed error of making new user during the installation of Debian Squeeze (it also error starting VNC server)

## [1.1.0]
### Added
- Added ability to install OS on SD card (without loop device)
- Added debug mode

## [1.0.9]
### Changed
- Language of OS matched the language of interface

## [1.0.8]
### Fixed
- Fixed error of make a disk image larger than 1 GB

## [1.0.7]
### Added
- Added script <INSTALL_DIR>/bin/linuxchroot
- Added information of mounted parts in SysInfo

## [1.0.6]
### Added
- Added information of storages in SysInfo

## [1.0.5]
### Added
- ARMEL/ARMHF support for SFTP (sftp-server)

## [1.0.4]
### Fixed
- Incomplete removal

### Changed
- Interface improvements

## [1.0.3]
### Added
- Added function to reconfigure the system

### Changed
- Improved backlight control

### Fixed
- Fixed problem with permissions via SFTP from Linux

## [1.0.2]
### Fixed
- Check SSH is running in SysInfo

## [1.0.1]
### Added
- Added information about ports on the title bar
 
### Changed
- Updated packages list of base system installation
 
### Fixed
- Fixed error of disk image creation
