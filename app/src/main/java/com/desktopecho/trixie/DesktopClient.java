package com.desktopecho.trixie;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import androidx.core.content.ContextCompat;

import com.freerdp.freerdpcore.domain.BookmarkBase;
import com.freerdp.freerdpcore.presentation.SessionActivity;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;

/**
 * Opens the container's desktop in the app's own RDP client (FreeRDP).
 *
 * The client logs in at once: it gives xrdp the primary user's name and a
 * password, and xrdp lets that user in from 127.0.0.1 without checking it
 * (pam_exec android-local in the image's /etc/pam.d/xrdp-sesman). There is
 * no login window, and the connection is not encrypted, as it never leaves
 * the device: xrdp listens for it on 127.0.0.1 alone.
 */
public class DesktopClient {

    private static final String HOST = "127.0.0.1";
    // The xrdp for this client: on 127.0.0.1 only, without encryption
    // (/usr/local/sbin/trixie-xrdp). Port 3389 is other computers', with
    // TLS.
    private static final int PORT = 3390;
    // The user Trixie creates, uid 1100; xrdp checks the name, not this
    // password.
    private static final int PRIMARY_UID = 1100;
    private static final String DEFAULT_USER = "android";
    private static final String PASSWORD = "trixie";

    /**
     * Opens the desktop, or brings back the session that is already open.
     */
    // The client is on its way: asked for, and its activity not started yet
    // (the container is told the scale first, and a start is waited for),
    // or started within the last OPENED_MS. Trixie Launcher's home screen
    // keeps its tricerasplash meanwhile, in place of the app's screen.
    private static final long OPENING_MS = 15000, OPENED_MS = 3000;
    private static volatile long openingSince;

    public static boolean isOpening() {
        long since = openingSince;
        return since != 0 && android.os.SystemClock.uptimeMillis() - since < OPENING_MS;
    }

    public static void start(Context context) {
        BookmarkBase bookmark = new BookmarkBase();
        bookmark.setLabel(context.getString(R.string.app_name));
        bookmark.setHostname(HOST);
        bookmark.setPort(PORT);
        final String[] user = primaryUser(context);
        bookmark.setUsername(user[0]);
        bookmark.setPassword(PASSWORD);

        // The desktop is as large as the screen, in full colour.
        BookmarkBase.ScreenSettings screen = bookmark.getScreenSettings();
        screen.setResolution(BookmarkBase.ScreenSettings.FITSCREEN);
        screen.setColors(32);

        // The graphics pipeline with RemoteFX, not H.264: the device encodes,
        // decodes and plays on the same cores. xrdp's RemoteFX encoder takes
        // about half the time of its H.264 one, and a frame appears whole.
        // Without the pipeline a frame is drawn in pieces as they arrive,
        // which tears video. Computers that connect through RDP still get
        // H.264, which xrdp prefers (/etc/xrdp/gfx.toml).
        BookmarkBase.PerformanceFlags flags = bookmark.getPerformanceFlags();
        flags.setGfx(true);
        flags.setH264(false);
        flags.setRemoteFX(true);
        flags.setWallpaper(true);
        flags.setTheming(true);
        flags.setFontSmoothing(true);
        flags.setFullWindowDrag(true);
        flags.setMenuAnimations(false);
        flags.setDesktopComposition(false);

        // Sound plays on the device, and the device's storage reaches the
        // desktop. So does the microphone, when the app may record: the
        // container's start hook grants that (/etc/trixie/boot), and the
        // client never stops to ask.
        BookmarkBase.AdvancedSettings advanced = bookmark.getAdvancedSettings();
        // RDP's own security, which that xrdp has without
        // encryption: the client does not ask for TLS first.
        advanced.setSecurity(1);
        advanced.setRedirectSound(0);
        advanced.setRedirectMicrophone(ContextCompat.checkSelfPermission(context,
                Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        advanced.setRedirectSDCard(true);
        advanced.setRedirectPrinter(false);
        advanced.setRedirectCamera(false);

        // The desktop's size, of the display's own (Settings, Display scale).
        // The container is told first, in /etc/trixie/display-scale: the
        // desktop sizes what it shows for the display's density, and has
        // fewer pixels for the same screen (trixie-scale-inputs).
        final int scale = PrefStore.getDisplayScale(context);
        final Intent intent = new Intent(context, SessionActivity.class);
        intent.putExtra(SessionActivity.PARAM_BOOKMARK, bookmark);
        intent.putExtra(SessionActivity.PARAM_DISPLAY_SCALE, scale);
        // A finger dragged on the desktop scrolls, as on a phone.
        intent.putExtra(SessionActivity.PARAM_FINGER_SCROLL, true);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        final Context app = context.getApplicationContext();
        final String target = PrefStore.getTargetPath(context);
        final String envDir = PrefStore.getEnvDir(context);
        final String apk = context.getApplicationInfo().sourceDir;
        final String mark = user[1].replace("\"", "\\\"") + "/.cache/trixie-session-menu";
        openingSince = android.os.SystemClock.uptimeMillis();
        new Thread() {
            @Override
            public void run() {
                RootShell.run("p=\"" + target.replace("\"", "\\\"") + "\"; case \"$p\" in \"\"|/*) ;; *) p=\"" + envDir + "/$p\" ;; esac; "
                        + tellScale(scale) + NoImeBar.script(apk) + awaitStarting(envDir), 10000);
                SessionActivity.buttonWaits();
                // Over the tricerasplash the app shows already, which the
                // client shows too until the desktop is there: no opening
                // animation (a new task slides in; the flag and the options,
                // as Android 14 still slid it with the options alone), a
                // window black from its first frame (the theme), and from
                // Android 12 no
                // splash screen of Android's (the app's icon on a light
                // screen), which the client's theme turns off
                // (windowDisablePreview) and, from Android 13, the launch
                // asks to be a plain colour if one comes all the same.
                final android.app.ActivityOptions options = android.app.ActivityOptions.makeCustomAnimation(app, 0, 0);
                if (android.os.Build.VERSION.SDK_INT >= 33)
                    options.setSplashScreenStyle(android.window.SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> app.startActivity(intent, options.toBundle()));
                openingSince = android.os.SystemClock.uptimeMillis() - (OPENING_MS - OPENED_MS);
                // Then, as the client opens, not before it (nothing waits for
                // it), whether this is a new login: no session of the user's
                // runs, or its menu has not been opened once yet
                // (trixie-text-focus keeps "PID STARTTIME" of the session's
                // xfce4-session in the mark when it has). The toolbar's button
                // keeps out of sight then until the desktop's panel is on the
                // screen.
                String answer = RootShell.run("p=\"" + target.replace("\"", "\\\"") + "\"; case \"$p\" in \"\"|/*) ;; *) p=\"" + envDir + "/$p\" ;; esac; "
                        + "s=; for d in /proc/[0-9]*; do read n < $d/comm || continue; [ \"$n\" = xfce4-session ] || continue; "
                        + "u=; while read k v r; do [ \"$k\" = Uid: ] && { u=$v; break; }; done < $d/status; [ \"$u\" = " + PRIMARY_UID + " ] || continue; "
                        + "t=$(cat $d/stat); t=${t##*\")\"}; set -- $t; s=\"${d#/proc/} ${20}\"; break; done 2>/dev/null; "
                        // a root without the rights to read the user's home (as on some
                        // devices) does not tell: the button is not hidden then
                        + "m=\"$p" + mark + "\"; if [ -z \"$s\" ]; then echo login=new; "
                        + "elif [ -r \"$m\" ] && [ \"$s\" != \"$(cat \"$m\" 2>/dev/null)\" ]; then echo login=new; else echo login=old; fi", 5000);
                // a new login: the desktop says when its panel is on the screen
                if (answer == null || !answer.contains("login=new"))
                    SessionActivity.showButton();
            }
        }.start();
    }

    /**
     * The shell commands that wait, 8 seconds at most (Android lets the app
     * open the client from the background only for a while after its last
     * activity), while the container
     * starts a session for the desktop ahead (trixie-desktop-warm holds the
     * lock on the user's /run/user folder until its Xfce runs): xrdp joins
     * the client to that session only once it has started, and a client
     * that logs in before makes a second one. Through the root of the
     * container's init (initd), where its /run is. flock opens the folder
     * itself: Android's shell opens a descriptor with exec close-on-exec.
     */
    private static String awaitStarting(String envDir) {
        return "i=; for d in /proc/[0-9]*; do read n < $d/comm || continue; [ \"$n\" = initd ] && { i=${d#/proc/}; break; }; done 2>/dev/null; "
                + "if [ -n \"$i\" ] && [ -d \"/proc/$i/root/run/user/" + PRIMARY_UID + "\" ]; then "
                + "n=0; while [ $n -lt 80 ] && ! \"" + envDir + "/bin/busybox\" flock -n \"/proc/$i/root/run/user/" + PRIMARY_UID + "\" true; do sleep 0.1; n=$((n+1)); done 2>/dev/null; fi; ";
    }

    /**
     * The shell commands that write the display scale (Settings, Display
     * scale) to the container's /etc/trixie/display-scale, where $p is the
     * container's root. A session starting reads it there.
     */
    private static String tellScale(int scale) {
        return "if [ -n \"$p\" ] && [ -d \"$p/etc/trixie\" ]; then echo " + scale + " > \"$p/etc/trixie/display-scale\"; "
                + "chmod 644 \"$p/etc/trixie/display-scale\"; fi; ";
    }

    /**
     * Has the container start a spare desktop session, when the desktop
     * opens at the container's start and no session runs, so that opening
     * the desktop joins one that runs. The container's
     * trixie-desktop-warm decides (whether its start opened the desktop,
     * whether a session runs, whether Android has the memory) and goes on
     * by itself: this waits for nothing.
     */
    public static void warm(Context context) {
        final String target = PrefStore.getTargetPath(context);
        final String envDir = PrefStore.getEnvDir(context);
        // Through the mounts of the container's init (initd), where its /run
        // is: this shell may have been started after them, in mounts of
        // its own. A plain chroot where nsenter is missing.
        // The spare session is scaled for the display scale it finds in
        // /etc/trixie/display-scale (trixie-scale-inputs), so it is told first
        final int scale = PrefStore.getDisplayScale(context);
        new Thread(() -> RootShell.run("p=\"" + target.replace("\"", "\\\"") + "\"; case \"$p\" in \"\"|/*) ;; *) p=\"" + envDir + "/$p\" ;; esac; "
                + tellScale(scale)
                + "w=\"/usr/bin/env -i PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin HOME=/root /usr/local/sbin/trixie-desktop-warm --spare\"; "
                + "i=; for d in /proc/[0-9]*; do read n < $d/comm || continue; [ \"$n\" = initd ] && { i=${d#/proc/}; break; }; done 2>/dev/null; "
                + "[ -n \"$i\" ] && [ -x \"$p/usr/local/sbin/trixie-desktop-warm\" ] && "
                + "{ if command -v nsenter >/dev/null 2>&1; then nsenter -t \"$i\" -m -- chroot \"/proc/$i/root\" $w; "
                + "else chroot \"$p\" $w; fi; } >/dev/null 2>&1 </dev/null &", 5000)).start();
    }

    /**
     * The name and home of the container's primary user, from its /etc/passwd.
     */
    static String[] primaryUser(Context context) {
        String target = PrefStore.getTargetPath(context);
        File root = target.startsWith("/") ? new File(target) : new File(PrefStore.getEnvDir(context), target);
        File passwd = new File(root, "etc/passwd");
        try (BufferedReader reader = new BufferedReader(new FileReader(passwd))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(":");
                if (fields.length > 2 && fields[2].equals(String.valueOf(PRIMARY_UID))) {
                    return new String[] { fields[0], fields.length > 5 ? fields[5] : "/home/" + fields[0] };
                }
            }
        } catch (IOException ignored) {
            // The container is not there, or not readable: the default name.
        }
        return new String[] { DEFAULT_USER, "/home/" + DEFAULT_USER };
    }
}
