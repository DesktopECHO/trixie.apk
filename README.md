# Trixie.apk
<img width="192" height="192" alt="image" src="https://github.com/user-attachments/assets/c9933895-5972-4fa2-b535-8fa96969759c" />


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
 - Linux programs draw with the device's GPU. GPU, the first of App settings, shows how and lets you choose another way that works on the device, or Software; a choice is used the next time Trixie starts ([GPU.md](GPU.md))
 - Automatic start with Android, chosen as Debian is installed and in App settings: tick it to turn it on, and tap its name to choose what starts and after how long. Server (GUI on-demand) starts the container alone; Desktop also opens the desktop once Android has started; Trixie.apk Launcher makes the desktop Android's home screen and opens it
 - Hold volume down while the app starts (with Trixie.apk Launcher: while the triceratops shows) to turn automatic start off and choose another home screen
 - Microphone and speakers (audio in/out) both work
 - AirPlay 2 (Shairplay-sync) makes any attached speaker visible to Apple devices on your network
 - Run Android studio on-device (requires at least 6GB RAM)

### Requirements:

- Android 5 (Lollipop) or newer device that has been rooted

### Install:

- Install [trixie.apk](https://github.com/DesktopECHO/trixie.apk/releases/latest/download/trixie.apk) and open the app.  
- Tap **Allow** if asked for permission to access files or run as root.  
- Tap **More Options** (**Three dots** at the top right of screen).
- Tap **Install**, and **OK** to confirm.
- The container will generate a password for remote access, use it for Pi-hole admin, SSH, or RDP login.  
- The host name is the device's name; **Host name** in Container setup changes it, from the next start.

- Default username is _android_ but you can change this in Container setup (in the menu at the top left) before you deploy.
- **Note**: The password appears only once when Trixie is deployed, make sure you record this information.  It is also copied to Android's clipboard.

<img width="1890" height="1364" alt="image" src="https://github.com/user-attachments/assets/6f05e7a4-34a7-4b5f-bdc8-7c63f8767ed7" />

- In a few minutes the Trixie deployment will complete and the Xfce Desktop session will appear.

<img width="1890" height="1063" alt="image" src="https://github.com/user-attachments/assets/9bdbf9fc-55d4-45d6-884f-e18dc5bbb278" />
   
## Post-Deployment:
 
- The bar at the top says what the instance does (Running, Stopped, Not installed) and the device's address, which follows the network as it changes.

- Below the console is one button that stops the Trixie instance while it runs (**[ ■ STOP ]**, which counts down 30 seconds first: **Stop now** skips the wait, a tap elsewhere cancels; then wait a few seconds for services to terminate) and starts it while it does not (**[ ▸ START ]**).

- To open or reconnect the desktop, tap the wide **Desktop** button below the console.  The button will appear dimmed when the desktop session is not available.  Before anything is installed the same button reads **Install**.

- Everything else is in the menu (**≡**), at the top left: **App settings** and **Container setup**, **Android settings** (the device's own), and under **Maintenance** **Install**, **Configure**, **Export** and **Status**.

- **Status** shows graphs of the last five minutes of the processor, the memory, the storage and the network, and battery protection: a graph of the level over the last 12 hours (yellow where it charged) with the two levels charging is kept between, and the temperature, current, voltage and power source. Each graph says how long a time it covers. Below are the system (with the screen and how long the device has run), the components (the GPU, the driver in use and the kernel's modules for it at core/gpu) and what is mounted.

- **Export** writes the container as an archive, by default `/sdcard/Documents/trixie.tar.gz` (`/data/local/tmp/` where Documents cannot be written); the name's ending (`.tar.gz`, `.tar.bz2` or `.tar.xz`) says how it is packed.

- To switch from Xfce to Android, click **Back to Trixie.apk** in the app menu.

- To manage Pi-hole, tap the icon in the app menu named **Pi-hole web admin**.  Paste the clipboard's contents into the password field and tap **Log in**.

**If your Android device has a battery and was unused for months or years, replace its battery.**  Old, worn, or abused Li-ion batteries can fail when pushed back into service.  Failure appears as a bulge in the battery, or worse a [**_thermal event_**](https://www.urbandictionary.com/define.php?term=unexpected+thermal+event).  A good battery provides [UPS](https://en.wikipedia.org/wiki/Uninterruptible_power_supply) protection for your device.

## Troubleshooting:

If something does not work, open a terminal on the desktop (or connect with SSH) and run:

```
sudo trixie-trouble
```

It asks what goes wrong, and after a minute or two says where the report is: a file named `trixie-trouble-`, the date and the time, in `/sdcard` (`/data/local/tmp` where `/sdcard` cannot be written).  Send that file to whoever is helping you.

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

