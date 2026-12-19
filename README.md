# Trixie.apk
<img width="192" height="192" alt="image" src="https://github.com/user-attachments/assets/c9933895-5972-4fa2-b535-8fa96969759c" />

<img alt="The desktop on a phone: the menu, the file manager, htop, Chromium and an Android app" src="fastlane/metadata/android/en-US/images/phoneScreenshots/6-xfce-mobile.png" />

### Project Goals

 - Trixie environment for Android behaves like a 'real' Debian server
 - Support 32 and 64 bit devices from Lollipop (Android 5.0) onward
 - Demonstrate performant XRDP with H.264 codec
 - Keep useful devices out of landfill

### Features

 - Debian 13 (Trixie) for use as a server or Xfce desktop
 - Preconfigured Pi-hole DNS ad-blocker with Unbound DoT forwarder
 - Performant Xfce mobile desktop interface optimized for touch: Single click to open, one-finger scrolling in apps
 - Desktop environment can be accessed on-device or remotely, and on-device sessions can be resumed over RDP
 - Linux programs draw with the device's GPU, set up automatically (Turnip, Hybris, VirGL or Venus). **GPU** in App settings shows the one in use and lets you choose another that works on the device. [GPU.md](GPU.md) lists the tested devices
 - Starts with Android in one of three ways, or not at all (**Automatic start** in App settings):
   - **Server (GUI on-demand)** starts the container and its services; the desktop opens when you tap **Desktop**
   - **Desktop** also opens the desktop once Android has started
   - **Trixie.apk Launcher** makes the desktop Android's home screen
 - Hold volume down while the app starts (with Trixie.apk Launcher: while the triceratops shows) to turn automatic start off and choose another home screen
 - Android apps run in windows on the desktop (Android 10 and newer)
 - The file manager opens shares on Windows computers, and archives such as zip and 7z
 - Battery protection keeps the charge between two levels you choose, for devices that stay plugged in
 - Microphone and speakers (audio in/out) both work
 - AirPlay 2 (shairport-sync) makes any attached speaker visible to Apple devices on your network
 - Run Android Studio on-device (requires at least 6GB RAM)

<img width="800" alt="Android's Settings in a window beside the file manager" src="fastlane/metadata/android/en-US/images/phoneScreenshots/2-android-and-files-fire-hd-8.png" />

### Requirements:

- Android 5 (Lollipop) or newer device that has been rooted
- 32 or 64 bit ARM processor

### Install:

- Install [trixie.apk](https://github.com/DesktopECHO/trixie.apk/releases/latest/download/trixie.apk) and open the app.  
- Tap **Allow** if asked for permission to access files or run as root.
- The app asks to install Debian. Choose what starts with Android (you can change it later in App settings) and tap **OK**. This downloads an image of about 400 MB.

<img width="800" alt="The Install question" src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-install-fire-hd-8.png" />

- To change the user name or host name first, tap **Cancel** and open **Container setup** in the menu (**≡**, top left). The default user name is _android_, and the host name is the device's name. Then tap the **Install** button.
- Debian starts when the install is done, and the console shows a generated password. Use it for Remote Desktop, SSH and Pi-hole admin.
- **Note**: The password appears only once, so make sure you record it.  It is also copied to Android's clipboard.

<img width="800" alt="The app after an install, with the password covered" src="fastlane/metadata/android/en-US/images/phoneScreenshots/4-app-fire-hd-8.png" />

- With **Server**, tap **Desktop** to open the Xfce desktop. With the other two it opens by itself.

<img width="800" alt="The desktop with its menu open" src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-menu-fire-hd-8.png" />

## Post-Deployment:
 
- The bar at the top shows the device's host name and address, with a dot that is green while Trixie runs.

- Below the console is one button that stops the Trixie instance while it runs (**[ ■ STOP ]**, which counts down 30 seconds first: **Stop now** skips the wait, a tap elsewhere cancels; then wait a few seconds for services to terminate) and starts it while it does not (**[ ▸ START ]**).  Hold **STOP** to restart it instead.

- To open or reconnect the desktop, tap the wide **Desktop** button below the console.  The button will appear dimmed when the desktop session is not available.  Before anything is installed the same button reads **Install**.

- Everything else is in the menu (**≡**), at the top left: **App settings** and **Container setup**, **Android settings** (the device's own), and under **Maintenance** **Install**, **Configure**, **Export** and **Status**.

- **Status** shows graphs of the last five minutes of the processor, the memory, the storage and the network, and battery protection: a graph of the level over the last 12 hours (yellow where it charged) with the two levels charging is kept between, and the temperature, current, voltage and power source. Each graph says how long a time it covers. Below are the system (with the screen and how long the device has run), the components (the GPU, the driver in use and its kernel modules) and what is mounted.

- On the desktop, **Resource/Device Info** in the app menu has graphs, the running programs and the battery's details.

<img width="800" alt="Resource/Device Info on the battery page" src="fastlane/metadata/android/en-US/images/phoneScreenshots/5-resources-fire-hd-8.png" />

- **Export** writes the container as an archive, by default `/sdcard/Documents/trixie.tar.gz` (`/data/local/tmp/` where Documents cannot be written); the name's ending (`.tar.gz`, `.tar.bz2` or `.tar.xz`) says how it is packed.

- To switch from Xfce to Android, click **Back to Trixie.apk** in the app menu.

- To manage Pi-hole, tap the icon in the app menu named **Pi-hole Admin**.  Paste the clipboard's contents into the password field and tap **Log in**.

**If your Android device has a battery and was unused for months or years, replace its battery.**  Old, worn, or abused Li-ion batteries can fail when pushed back into service.  Failure appears as a bulge in the battery, or worse a [**_thermal event_**](https://www.urbandictionary.com/define.php?term=unexpected+thermal+event).  A good battery provides [UPS](https://en.wikipedia.org/wiki/Uninterruptible_power_supply) protection for your device.

## Troubleshooting:

If something does not work, open a terminal on the desktop (or connect with SSH) and run:

```
sudo trixie-trouble
```

It asks what goes wrong, and after a minute or two says where the report is: a zip file named `trixie-trouble-`, the date and the time, in `/sdcard` (`/data/local/tmp` where `/sdcard` cannot be written).  Send that file to whoever is helping you.

The report covers the device, the app, the container, the desktop, the logs and the GPU, which it tests each way Linux programs can draw.  Its `SUMMARY.txt` lists what stands out.  Names, accounts, passwords, network addresses, serial numbers, file names and the apps you installed are taken out, and browsing history is not collected.  Nothing is sent anywhere, and you can open the file and read it before you send it.

If the desktop does not start, run it from a root shell in Android (`adb shell`, then `su`):

```
sh /data/data/com.desktopecho.trixie/files/bin/trixie shell trixie-trouble
```

If the device restarts during the GPU tests, the report has what was gathered before them.  `sudo trixie-trouble --no-gpu-tests` leaves them out.

## #StupidAndroidTricks
- Android Studio building trixie.apk on a 2018 Razer Phone 2:

<img width="1500" height="750" alt="IMG" src="https://github.com/user-attachments/assets/0e801772-16a8-4d78-aeb5-e343d610b411" />

- From a PC (or iPad), RDP into your Android device and run scrcpy over ADB to virtually control the screen. Watch out for inception events!

![IMG_6891 (1)](https://github.com/user-attachments/assets/2f0a0ea4-3ba7-4fd6-9f94-e46396e9dd7a)

