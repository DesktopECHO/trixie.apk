# Changelog

## [2.0.6] - 2026-12-25

### Changed
- The Whisker menu has a page for Pi-hole: turn blocking on or off or pause it, on both Pi-holes at once, and see the totals, the last 24 hours and the latest queries.
- The Whisker menu scrolls smoothly, where it moved a whole row at a time.
- The Whisker menu opens on the page last tapped in its sidebar.
- The menu's fades are smoother.
- Switching programs from the taskbar is three to five times faster.
- Lists scroll two to three times as fast in the Whisker menu and in GTK programs such as Thunar, and spring back at their ends.
- The Whisker menu opens sooner and closes twice as fast.
- The desktop shows with its menu already laid out: the start-up picture stays until the menu is open.
- The Pi-hole page's Blocking switch is larger.
- The desktop's background is dark grey, with a grey band under the top panel.
- The desktop can install and remove packages, and run pkexec, without a password (polkit and PackageKit).
- The app and the desktop use less of the processor while nothing happens.
- The images have Debian's latest updates.

### Fixed
- Turning the device with the Whisker menu open no longer closes it or leaves a black screen.

## [2.0.5] - 2026-12-24

### Changed
- The desktop opens about 3 to 4 seconds sooner on slower devices.
- The desktop opens up to 2 more seconds sooner on devices with older Linux kernels (3.x and 4.x).
- Less battery use while nothing plays: the sound output sleeps when it is silent.
- The app's own desktop no longer receives a second, silent copy of the sound.
- Remote desktop from a computer shows more frames a second where the device's video encoder is the limit: about a third more on an RK3288.
- The desktop is smoother on the device's own screen: a scrolling window went from 48 to 59 frames a second on a OnePlus Nord N200.
- The images have Debian's latest updates.
- `trixie help` shows the app's version.

### Fixed
- `trixie shell` on a running Debian no longer restarts the GPU renderer and the video encoder: programs drawing with the GPU keep running, and a computer connected by remote desktop keeps the device's encoder.
- Chromium's window fits the screen on phones with a larger font size in Android: its sides, with the Back button, were cut off.
- Holding the Settings, Restart or Power Off button in the Whisker menu acts while the finger or mouse button is still down, not when it is let go.
- The Restart and Power Off question fades in, and fades back to the Whisker menu when it is cancelled.

## [2.0.4] - 2026-12-21

### Changed
- Battery protection starts out off where the device's own charge limit is on (LineageOS, Pixel), and App settings and Status say so.
- Status says when a device can't pause charging.
- Chromium shows web pages dark, also those without a dark theme of their own. To turn it off, set `chrome://flags/#enable-force-dark` to Disabled.
- The images have Debian's latest updates and Pi-hole 6.7.

### Fixed
- Uninstalling an app on Android 17 no longer restarts Android while Debian runs.
- Battery protection no longer restarts a Fire 7.
- Battery protection keeps running when the app is updated.
- Charging no longer stays paused when battery protection is turned off during an update of the app.

## [2.0.3] - 2026-12-21

### Changed
- The images have Debian's latest updates, including Samba 4.25.4.
- Install asks for the user name and password, and adds a fourth choice, Disable autostart. Users are now prompted to create a username and password at deployment time.
- Install indicates the download's size and free space.
- Remote desktop perofrmance improvements.
- Android app windows have a thin light outline around them and their title bar, like the desktop's other windows.
- Resource/Device Info's power chart goes up to its highest value rather than a 15 W maximum.
  
### Fixed
- Tweaks to allow accessing the local network on Android 17.
- Chromium's window is drawn with the GPU on Android 17.
- Automatic start no longer unintentionally starts the container while it is being installed.
- An install that was cut short/corrupted is not started, and the app asks to install again.
- Resource/Device Info properly names the GPU and display drivers.
- Programs that draw with desktop OpenGL (glxgears, glxinfo, About Xfce) no longer crash on the Rabbit R1 and other PowerVR phones: the images carry the libhybris build that has this fix.

## [2.0.2] - 2026-12-19

### Changed
- The container's init system is built with Debian's Go.

## [2.0.1] - 2026-12-19

### Added
- The file manager shows Windows computers under Network, and any program can open files on a network share.
- The file manager can open and create archives (Xarchiver), including 7z and bzip2.
- `sudo trixie-trouble` collects troubleshooting information into a zip file on `/sdcard`. Personal information is removed, and nothing is sent.

### Changed
- `trixie-init` and the programs for the file manager are part of the images.
- The "Server (no GUI)" start option is now "Server (GUI on-demand)", as the desktop can still be opened.
- The "Desktop" start option opens the desktop once Android has started, where it only made it ready to open.
- The console and About say in one sentence what the app does; the console no longer lists the steps to install Debian.
- Install has Server chosen at first, in place of Trixie.apk Launcher.
- Install says that it downloads the Debian image from GitHub, and how large it is, before it starts.
- The app no longer asks Android to allow unencrypted HTTP, which it does not use.

### Fixed
- Windows computers can be reached by their `.local` name, such as `smb://nuc.local/`.
- Fixed a `module-x11-publish` error in the journal at every login.

## [2.0] - 2026-12-11

### Added
- Linux programs draw with the device's own GPU wherever it can be reached: Turnip on Snapdragon's Adreno 6xx and 7xx (OpenGL 4.6 through Zink), the device's own OpenGL ES driver through libhybris on Mali and other GPUs (OpenGL up to 2.1 through gl4es, and `trixie-gles` to start a program on it), and Vulkan through Venus on Android 8 and newer. The container's start picks the way that works, else virgl or software as before; a full-screen glxgears runs at about 150 fps on a moto e20, where virgl gave 55. GPU.md says how it works.
- GPU, the first of App settings, chooses how Linux programs draw: Automatic, or one of Turnip, Hybris, VirGL and Software. It lists only those that work on the device.
- Chromium draws pages on the GPU where Turnip or a driver with OpenGL ES 3.0 drives it: on a Mali-G57 WebGL runs at 58 fps where software gave 10.5.
- Resources, GNOME's system monitor, is in the menu as "Resource/Device Info": the programs and processes, and graphs of the processor, the memory, the drives, the network and, where there is one, the battery over 12 hours. Its Device Info names the device, its processor, memory, GPU and the driver in use.
- Status names the processor and its cores ("Snapdragon 480", "2× Kryo 4XX Gold + 6× Kryo 4XX Silver"), the memory's type, the GPU with its driver and modules, and the device's address. Its graphs cover the last five minutes and are full when it opens; the battery's level and power cover 12 hours, with the limits of battery protection.
- The Whisker menu has Restart and Power Off buttons, which ask first with a 30-second countdown. Holding the app's STOP button restarts the container.
- The tricerasplash: with Trixie.apk Launcher, the screen is black with the triceratops and the console while the container starts, stops or restarts, and the desktop opens without a jolt or Android's own splash screen.
- Desktop notifications (xfce4-notifyd), which reach Android's while the desktop is not in front.
- A program started from the menu or the panel shows at once in the panel, under a turning ring, until its window opens; a second tap does not start it again in the meantime.
- Volume down held while the app starts turns automatic start off and asks for Android's home screen: the way out of a device whose home screen is the desktop.

### Changed
- Chromium searches with Google, and its new tab has a nearly black background. Both can be changed: in Settings > Search engine, and with the pencil on the new tab.
- The container's init system is a Debian package, `trixie-init`, in place of `systemd-sysv`: the app brings it and installs it as it starts the container, so dpkg knows all its files and an upgrade of systemd leaves it alone.
- Starts and stops are much faster, as a start uses what the last one found out: on a OnePlus Nord N200 the desktop is there after 8.5 seconds instead of 27, and on a Fire 7 after 18 instead of 44. A start no longer waits for a network.
- Automatic start is one option, the first of App settings, with what starts and the delay in one window. Install asks for it too, with a list of the three in place of the checkbox; Trixie.apk Launcher is chosen at first. A start from the app always opens the desktop.
- STOP counts 30 seconds down before the container stops; Stop now stops it at once. A stop asks the desktop's programs to end first.
- The app's top bar shows the host name and address in bold, with a coloured dot for the state. The console no longer shows neofetch at a start; what it said is in Status and Device Info.
- The Whisker menu opens under the panel, which stays in view, opens at once when the last window closes, and Home always brings it up on its Favorites.
- Windows dissolve into one another instead of being drawn in pieces, stick to the edges only when they reach them, and keep their halves of the screen when the device turns. Upright, title bars have no minimize button.
- Android's navigation and status bars stay hidden while the desktop is on the screen, the keyboard up included.
- Chromium shows pages at 100% with large fonts, starts in half the time in a 32-bit container, and stays at version 150, the last that does not leave full screen by itself.
- Trixie.apk is one of Android's home apps from its first start, and an update of the app updates its environment at once, before the next start.
- GTK 4 programs, as Resource/Device Info and Ptyxis, show no tooltips for a new user, as GTK 3 ones already did not.
- Chromium shows no tooltips, neither its buttons' nor a page's.
- QTerminal has no menu bar for a new user. A right-click has "Toggle Menu" to bring it back.

### Fixed
- A stop with Chromium open no longer takes a device with a 32-bit container and an old 64-bit kernel, as the G-Box's 3.14, down until its power is pulled, nor does a crash of Chromium. Such a kernel fails at the breakpoint a crashing 32-bit Chromium ends itself with; the app makes it an instruction every kernel knows.
- Chromium closes as it should at a stop, and no longer says "Chromium didn't shut down correctly" at the next start: it is asked before its helpers and the X server, where all were asked at once and it crashed.
- A tap in a text field of an Android app on the desktop opens the keyboard on Android 11 to 13, where none came. The menu closes that keyboard as it opens, and what is typed next goes to the program in front.
- The row above the open Whisker menu is filled from side to side wherever the triceratops has been moved to; what was behind the menu showed beside it. With the triceratops at the right edge, no empty square shows beside the programs' icons.
- Logins have a session again on kernels without pidfds (before 5.3): `libtrixie-pidfd.so` answered only forky's systemd, and trixie's refused each login with "Inappropriate ioctl for device". `loginctl` lists them, and Ptyxis opens a shell where it showed "Failed to connect to user scope bus".
- `systemd-logind` no longer keeps a processor core busy after `apt-forky-upgrade` on kernels older than 5.3: `libtrixie-pidfd.so`, which tells it when a session's process ends, looked at the process without a pause instead of four times a second.
- `apt` keeps its network after an update of Debian's `base-passwd`, as `apt-forky-upgrade` brings: the update took the user `apt` downloads as out of Android's network group, and every download failed with "Temporary failure resolving". A container this has happened to is put right at its next start.
- After `apt-forky-upgrade`, a sidebar open over the page, as in Resource/Device Info on a narrow screen, has its background again: the page showed through it.
- The line a shell opens with names the Debian that is installed after `apt-forky-upgrade` or a point release. It kept the version the container was installed with.
- `apt` no longer shows "libtrixie-….so.source is not an ELF file" for each of Trixie's libraries: the checksums it named are in `/usr/local/src/trixie` now.
- In Chromium the keyboard opens only for a tap: in a text field, the address bar included, or on what puts the cursor in one, as a search button does. It opened whenever a page or a new tab put the focus in a field by itself.
- Chromium's toolbar has no home button. Settings, Appearance turns it on.
- Chromium's address bar has no AI Mode button, which covered more than half of it on a phone held upright. "Always show AI Mode" in the address bar's right-click menu brings it back.
- Chromium's menus, as the one behind ⋮, show at the first tap on a device that draws with Turnip. They opened, but were not to be seen until a second tap.
- The keyboard stays open as a space is typed in Chromium's address bar. Chromium highlights a suggestion then and says that it has the focus, for which the keyboard closed.
- A tap on Chromium's address bar selects the address and no more: Chromium's bar of Cut, Copy and Paste opened over the tabs each time, with a handle below the address. A finger held there opens the right-click menu. On a device where Chromium is drawn smaller, as a Fire 7, the desktop knows where the address bar is.
- Copy and paste work every time, and so does the right-click menu of Chromium's address bar, which could stop opening until Chromium was started again: when two programs asked for the clipboard at once, xrdp answered only one, and Chromium waits for the answer with that menu (`libtrixie-clip.so`).
- A tap in a page's text field opens the keyboard where the page had put the focus in it as it loaded and moved it since, as Pi-hole Admin's password field.
- The keyboard stays open after a paste in a page's text field, and while a right-click menu is open or as something is picked from it, as in the text editor and the terminal.
- The right-click menu of Chromium's address bar is a third narrower: "Manage search engines and site search" is "Search engines" there, in each of Chromium's languages. It stays so after an update of Chromium.
- A tap on a video on YouTube's mobile site shows its controls and leaves them up: they went away again at once. The desktop told Chromium of a mouse move with each touch.
- Back in full screen in Chromium, as for a video, leaves full screen; it minimized Chromium. Back closes the desktop's own dialogs and menus, for which the app sent the wrong key.
- On the device's own GPU driver, a program no longer starts with lines such as `library "libmaliinstr.so" not found`: they name optional Android libraries, and the program draws without them.
- The desktop has the right scale for a Remote Desktop connection from a 1920x1080 or 2560x1440 screen.
- Taps in Android apps' windows are no longer lost, and an app's window closes as soon as its app is gone.
- Trixie always has all of the processor, also when started while the app was in the background (moto e20).
- The keyboard opens again after Android has lost track of it.
- On kernels older than 3.17 (Fire 7, Fire HD 8, G-Box Q3, an RK3288 box): updates of dbus and OpenSSH install, root can ping, the desktop opens after `apt-forky-upgrade`, and stopping and starting Trixie no longer restarts the device.
- The device's GPU driver still works after Trixie is stopped and started.
- On Android 6 the app no longer stands still with grey buttons, and the app no longer closes when it comes back while the console is busy.
- Full screen in Chromium on an Adreno: the "To exit full screen" box goes away, and Chromium no longer leaves full screen by itself.
- An update of the app replaces files that root had copied in, where it stopped at the first one.

## [1.3.0] - 2026-12-09

### Added
- Android's apps in the desktop: the Android menu opens each app of the device in a window of its own, on an Android display made for the window that has its size and follows it, and the window sends the app the pointer and the keyboard. The menu follows the apps installed on Android, with their names and icons.
- A tap on the desktop shows a tiny drop of water where the finger landed: a bead with a ring spreading from it.



### Changed
- The app's main screen is laid out anew around the console, which is framed and marks `[OK]`, `[SKIP]`, `[FAIL]` and the lines that open and close a command in colour. One wide button below it is the action of the moment (Install until a container is installed, then Desktop) and one beside it starts or stops the container. The bar says whether the container runs, with the device's address.
- The app's menu ( ≡ ) is laid out anew: the app and what its container does at the top, App settings and Container setup under "Trixie", "Android settings" (new: it opens the device's own settings) under "Device", Install, Configure, Export and Status under "Maintenance", and About, with the app's version, and Exit at the bottom. It covers most of the screen and has two columns, three with the screen on its side. The menu at the bar's other end ( ⋮ ) is gone, and Clear with it.
- Status, in the menu, is a screen of its own: graphs of the last minute of the processor, the memory and the network, drawn anew every second, over what Status printed in the console, laid out as cards (the system, the components, the mounted parts). Battery protection, right under the graphs, is the level as a bar (blue below the level charging resumes at, green up to the level it pauses at, yellow above), whether charging is paused, and the temperature, current, voltage and power source, read again every 5 seconds.
- The dark theme has the colours of the desktop's own theme: the console and the menu are the colour of its windows and its Whisker menu.
- The web terminal is removed: its pages, its httpd service and its settings (it was off unless turned on in the app's settings file). The app's telnet service stays.
- "Updating operating environment" is a panel over the console that cannot be dismissed and appears in place, without animation, after the main screen; an update not done after 60 seconds is given up, with the error said.
- Container setup has **Host name**, above User name: the name the device and the container take at every start (without one, the device's name, as before). The app sets it; the container's own start script no longer does.
- Dialogs are rounded cards in the theme's colours, with the main button filled; checkboxes, switches and text fields are the app's blue. In App settings and Container setup the text starts at the screen's edge, with no empty strip before it.
- Export offers `/sdcard/Documents/trixie.tar.gz` (`trixie32.tar.gz` for 32-bit) as the archive, or `/data/local/tmp/` where root cannot write to Documents, and makes a missing folder.
- In the light theme the console's text is near black and the screen around the console is darker than it.
- The device's address on the main screen follows the network: it changes when the device joins another network and goes when it leaves one, instead of staying as it was when the screen opened. A Wi-Fi or Ethernet address is shown before a mobile network's.
- Battery protection keeps the battery between a minimum and a maximum charge while a charger is in (30% and 50% by default), instead of pausing charging at 60%. Its checkbox turns it on and off, and a tap on it sets both limits in one dialog. The minimum can be 10 to 95%, and the maximum at least 5% more, up to 100%, which meant off before: at 90% and 100% a full battery is not topped up until it is down to 90%. On a device without a battery, a TV box whose kernel makes up a test battery included, it is off and greyed out. It starts with the device, and keeps working when Android closes the app or the app is updated.
- Status shows whether battery protection is on and its limits.
- The Whisker menu fades in and out at the device's own pace, and opens sooner on an old device: about a quarter of a second sooner on a Fire 7 (2017). On that device it used to close a second after it was asked to.
- With Android's keyboard open, a window brought to the front takes the keyboard's room over from the window before it, instead of every maximized window getting its height back and losing it again. Where the keyboard closes, the desktop's picture no longer shows for a moment where the keyboard was.
- The app's own desktop client connects to a port of its own, open to the device alone (127.0.0.1:3390), without encryption: the picture never went through it, and the device did the work of TLS for its own keys and sound. Other computers connect to port 3389 as before, with TLS.
- Volume Control opens as high as its content, across the top of the desktop, instead of maximized.
- The Whisker menu is framed as the File Manager is: its categories start at the screen's edge, with a line between them and the programs.
- Thunar's status bar (the count of files and the free space) has its text at the right and the colour of the side pane.
- When the device turns, the screen fades to black and the desktop fades back in once it has settled at its new size: the wallpaper is drawn and the windows are in their new places, so nothing moves after it shows again. The cover used to go as soon as the desktop had its new size.
- An Android app's window keeps its picture as it was, unscaled, while it is resized, instead of a stretched and blurred one, and an app opens in its window without Android's opening animation.
- An Android app's window closes when Back at the app's first screen sends the app to the background.
- An Android app's window sticks to the desktop's edges as it is dragged near them, as other windows do, and its border has the colour of its title bar.
- One finger dragged in an Android app's window scrolls the app every time: the app also got a mouse click held where the finger went down, so most drags did nothing.
- A finger held still in Chromium opens its menu with Paste again, instead of a small Paste bubble that did not paste.
- A finger on the top bar of an Android app's window moves the window again, and takes a maximized one off the top.

### Fixed
- SSH logins work on devices with a kernel older than 3.17 (Android 5 and 6 boxes, older phones). OpenSSH 10 closed every connection before the key exchange there, as glibc could not get randomness inside sshd's sandbox without the kernel's `getrandom()`. `libtrixie-random.so` gives sshd and other programs `arc4random()` on those kernels only (`contrib/random`). A container made from an earlier image gets it with `sudo trixie-lib-build random` and a restart of the container.
- A container set up before this version also gets no scrollbars in programs and Chromium's pages, and the wide button for Xfce's settings in the Whisker menu: they came only with a new Debian image.
- Message dialogs, menus, drop-down lists, popovers and tooltips have square corners too, in GTK and Qt programs, like windows.
- A tap in the Whisker menu's search field opens the keyboard also when the menu was already open as the desktop came back (after the app was updated or Android closed it, or the menu the desktop opens with).
- A charger that stopped by itself is started again. Battery protection tries on a full battery how the device can pause charging, and the charger chip of a Razer Phone 2 then took nothing more from its charger, with every setting back at its own value: the battery ran down, 50% in 45 minutes. Its input is turned off and on when a charger is in, the device takes nothing from it and charging is not paused.
- Battery protection, stopped while charging was paused, could leave a shell running for ever on a whole processor (a Fire 7 stayed warm and drained): BusyBox's shell, in a script that had caught a signal, read nothing and never waited again. The shell is fixed, and a protection that does not stop is ended.
- Programs that have ended no longer stay behind as zombies on devices with an Android kernel from 4.9 to 4.19 (a moto e20, a Razer Phone 2): the desktop left one for every program it ran, over a hundred in twenty minutes. Those kernels have `pidfd_open()` without the `waitid()` that goes with it, which GLib relies on; `libtrixie-pidfd.so` now does that wait itself. A container made from an earlier image gets it with `sudo trixie-lib-build pidfd` and a restart of the container.

## [1.2.2] - 2026-12-07

### Added
- Battery protection, in the app's settings: charging pauses at a maximum charge (60% by default), so a device left on its charger is not held at 100%; a device already at 100% comes down to it. It works on most devices, MediaTek ones such as the Fire 7 included.
- Dragging a finger on the desktop scrolls what is under it, up and down or sideways, as on a phone, smoothly and with a flick that carries on. A drag that starts up or down stays up and down, and one that starts sideways stays sideways. Hold the finger still a moment to select text or drag; hold and lift to right-click. A small gray dot shows where the finger is.
- The desktop gets the room under Android's keyboard with gesture navigation (Android 12 and later), and "Hide navigation bar" keeps the navigation bar hidden, also with the keyboard open.

### Changed
- The desktop opens from a computer icon near the top left of the app's screen, and the app's menu is simpler: Profiles is gone, Settings is now App settings and Properties is Container setup. "Desktop autostart" in App settings decides whether the desktop opens when the container starts.
- File dialogs, Thunar and menus are easier to use with a finger: larger text, buttons and rows. Programs and Chromium's pages show no scrollbars, as a finger drags the view itself. Dialogs open with their title bar at the top, and the window in front stays above Android's keyboard.
- Chromium (Mobile) shows pages at 150%, and comes first in the menu's favourites.
- Qt programs such as QTerminal change scale with the rest of the desktop.
- Export suggests trixie32.tar.gz for a 32-bit Debian container and trixie.tar.gz for a 64-bit one, the names of the release's images.
- Status clears the console first, and ends with battery protection's state: the battery, the limit, the charging switch in use and whether charging is paused.

### Removed
- The Lock Home and Recents setting.

### Fixed
- Dragging windows works as expected again: to the top to maximize, to a side for half the screen, and down from maximized to a usable size.
- Android's status bar no longer stays over the desktop after a swipe from the top.

## [1.2.1] - 2026-12-04

### Added
- Display scale, in the app's settings: a dense screen can show a smaller desktop, enlarged, for less CPU.
- The desktop opens much sooner: a session is kept ready, and the Whisker menu is up in seconds.
- The desktop's toolbar is one button, the size of the panel: a tap opens the Whisker menu, a long press the keyboard, and a drag moves it. The panel follows the button.
- Xfce's Settings window has larger icons and text, and a window too large for the screen is fitted to it.
- Chromium's Memory Saver is on, leaving more memory to Android and the desktop.

### Changed
- The built-in desktop client takes the picture straight from the container: more frames a second for less CPU.
- The Whisker menu, dialogs and the keyboard's extra keys stay in place as the keyboard opens and the device turns, and a swipe from the top no longer pulls Android's notifications over the desktop.
- Windows have square corners, and the Whisker menu is opaque.
- A new container's password is also put on Android's clipboard, and new installs go in the app's `debian` folder.

### Fixed
- The journal, `apt-forky-upgrade` and logins work after the upgrade to forky on older kernels, such as the Fire HD 8's, and `nextcloudpi-install` no longer stops at redis-server on older ARM64 kernels.
- Opening the desktop while its session starts no longer makes a second, squashed session.

## [1.2.0] - 2026-11-25

### Added
- initd runs the container's services from systemd unit files: `systemctl`, `journalctl` and `loginctl` work as in Debian.
- Trixie.apk has its own Remote Desktop client, for Android 5.0 and newer, with OpenGL through the device's GPU (which Chromium uses too). The desktop follows the device as it turns, opens Android's keyboard for text fields, and scales itself for a computer that connects through RDP, with sound.
- `nextcloudpi-install` installs NextcloudPi.
- Trixie.apk keeps running in the background, for a device that serves around the clock.

### Changed
- Free fonts and one theme for GTK, Qt and the window manager, and Chromium comes with uBlock Origin Lite, which is in the image: it blocks from the first page of a new user's Chromium, without waiting for the Chrome Web Store, and keeps itself up to date from there.

### Fixed
- Trixie.apk runs on Android 5 and on kernels as old as Linux 3.10, and Chromium no longer crashes on 32-bit ARM devices.
- Pi-hole, MariaDB, Samba, AirPlay and NextcloudPi's services start reliably.
- The app is fully translated in all twelve languages.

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
