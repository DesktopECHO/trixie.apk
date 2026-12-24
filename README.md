# <img width="40" height="40" alt="image" src="https://github.com/user-attachments/assets/c9933895-5972-4fa2-b535-8fa96969759c" /> · Trixie.apk 

<img alt="The desktop on a phone: the menu, the file manager, htop, Chromium and an Android app" src="fastlane/metadata/android/en-US/images/phoneScreenshots/6-xfce-mobile.png" />

### Project Goals

 - Provide an easy way to deploy a Debian Linux server that _**just works**_, letting you concentrate on projects higher-up the stack like hosting [Pi-hole Ad-blocking DNS](https://pi-hole.net/) or [Nextcloud](https://nextcloudpi.com/)
 - Support 32 and 64 bit devices from Lollipop onward (Android 5 to 17)
 - Performant and resumable login sessions that are able to move from the device to any 'big screen' PC/Mac/Linux/Android endpoint over RDP, and back to the device (This is **TeX**: Trixie's not Dex)
 - Provide an enjoyable user experience:  NO squinting, NO UI elements too infuriatingly tiny to tap on a small screen
 - Repurpose any old Android device you have laying around into a server capable of doing _real_ work

### Features

 - Debian 13 (Trixie) for use as a server or Xfce desktop
 - Preconfigured Pi-hole DNS ad-blocker with Unbound DoT forwarder
 - Performant Xfce mobile desktop interface optimized for touch: Single click to open, one-finger scrolling in apps
 - Linux programs use the device's GPU to its best ability, and automatically chooses Turnip, Hybris, or VirGL based on your hardware. [GPU.md](GPU.md) lists the tested devices
 - Starts with Android in one of three ways, or not at all (**Automatic start** in App settings):
   - **Server (GUI on-demand)** starts the container and its services; the desktop opens when you tap **Desktop**
   - **Desktop** also opens the desktop once Android has started
   - **Trixie.apk Launcher** switches to Debian/Xfce as the primary way you interact with your device, booting it straight into Xfce.
 - Android apps are able to run side-by-side in windows on the desktop (Android 10 and newer)
 - Battery protection keeps the charge low, between two levels you can customize (default is 30% to 50%). It is off by default where the device's own charge limit is on
 - Microphone and speakers (audio in/out) both work
 - AirPlay 2 (shairport-sync) makes any device-attached speaker visible to Apple devices on your network
 - Run Android Studio on-device (requires at least 6GB RAM)


<img width="800" alt="Android's Settings in a window beside the file manager" src="fastlane/metadata/android/en-US/images/phoneScreenshots/2-android-and-files-fire-hd-8.png" />


### Requirements:

- Android 5 (Lollipop) or newer device **that has been rooted**
- 32 or 64 bit ARM processor

### Install:

- Install [trixie.apk](https://github.com/DesktopECHO/trixie.apk/releases/latest/download/trixie.apk) and open the app.  
- Tap **Allow** if asked for permission to access files or run as root.
- Trixie.apk will ask to install Debian. Enter a user name and password, and choose what happens when Android starts (**Server**, **Desktop**, **Launcher** or **Disable autostart**).
- Tap **Install** and it will download the filesystem image and start the Debian container.

<img width="800" alt="The Install dialog" src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-install-fire-7.png" />

- When the deployment is complete, container services start up and the system is ready for use.  Your password is set for Remote Desktop, SSH, and Pi-hole access.

- Tap **Desktop** to open the Xfce desktop environment.  It will open automatically if **Desktop** or **Launcher** was selected at install.

## Post-Deployment:

### The app

- The bar at the top shows the device's host name and address, with a lamp that turns green when Trixie is ready.
- To open or reconnect the desktop, tap the blue **Desktop** button below the console.  The button turns gray when the desktop session is not available.
- The container **Start** / **Stop** button is next to the **Desktop** button.  To restart, long-press **Stop**.
- Administrative options are in the menu (**≡**), at the top left: **App settings** and **Container setup**, **Android settings**, and under **Maintenance** are **Install**, **Configure**, **Export** and **Status**.
- **Status** shows graphs of the last five minutes of processor, memory, storage and network activity.  Battery history shows a graph of the charge level over the last 12 hours (yellow when it is charging) along with temperature, current, voltage and power source.
- **Export** writes the container as an archive, by default `/sdcard/Documents/trixie.tar.gz` (`/data/local/tmp/` where Documents cannot be written); the name's ending (`.tar.gz`, `.tar.bz2` or `.tar.xz`) says how it is packed.

<img width="800" alt="The app's menu" src="fastlane/metadata/android/en-US/images/phoneScreenshots/4-app-menu-fire-7.png" />

<img width="800" alt="Status, with battery protection" src="fastlane/metadata/android/en-US/images/phoneScreenshots/7-status-fire-7.png" />

### The desktop

- Tap the triceratops to open the app menu, long-press it to show or hide the on-screen keyboard, and drag it to move it.
- At the bottom right of the app menu are the _Settings_, _Shutdown_, and _Reboot_ buttons.  To prevent accidental activation, a long-press is needed to select one of these options.
- To open the deployment console, click **Back to Trixie.apk**
- To manage Pi-hole, tap the icon in the app menu named **Pi-hole Admin**.  Enter your password and tap **Log in**.
- **Resource/Device Info** displays statistics like the app's **Status**, as well as a task manager displaying running apps and processes, along with a kill button when needed.

<img width="800" alt="The desktop with its menu open" src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-menu-fire-hd-8.png" />

<img width="800" alt="Resource/Device Info on the battery page" src="fastlane/metadata/android/en-US/images/phoneScreenshots/5-resources-fire-hd-8.png" />

## Feedback:

Trixie.apk does not sent back telemetry of any kind, which makes it difficult to know how installations go for end-users.  You can submit reports about your install experience on the [Discussions](https://github.com/DesktopECHO/trixie.apk/discussions) page.  Be sure to include your device's make and model.  The feedback is apprecitated!  

## Troubleshooting:

If something does not work, open a terminal on the desktop (or connect with SSH) and run:

```
sudo trixie-trouble
```

It will ask what went wrong, and after a minute or two says where the report is: a zip file named `trixie-trouble-`, the date and the time, in `/sdcard` (`/data/local/tmp` where `/sdcard` cannot be written).

The report covers the device, the app, the container, the desktop, the logs and the GPU, testing each way Linux can draw the display.  Its `SUMMARY.txt` lists what stands out.  Names, accounts, passwords, network addresses, serial numbers, file names and the apps you installed are taken out, and browsing history is not collected.  Nothing is sent anywhere, and you can open the file and read it before you send it anywhere.

If the desktop does not start, run it from a root shell in Android (`adb shell`, then `su`):

```
sh /data/data/com.desktopecho.trixie/files/bin/trixie shell trixie-trouble
```

If the device restarts during the GPU tests, run  `sudo trixie-trouble --no-gpu-tests` and the findings will be appended to the new run.
