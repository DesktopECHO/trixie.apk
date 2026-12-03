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
 * no login window, and xrdp's own certificate is accepted without asking, as
 * the connection never leaves the device.
 */
public class DesktopClient {

    private static final String HOST = "127.0.0.1";
    private static final int PORT = 3389;
    // The user Trixie creates, uid 1100; xrdp checks the name, not this
    // password.
    private static final int PRIMARY_UID = 1100;
    private static final String DEFAULT_USER = "android";
    private static final String PASSWORD = "trixie";

    /**
     * Opens the desktop, or brings back the session that is already open.
     */
    public static void start(Context context) {
        BookmarkBase bookmark = new BookmarkBase();
        bookmark.setLabel(context.getString(R.string.app_name));
        bookmark.setHostname(HOST);
        bookmark.setPort(PORT);
        bookmark.setUsername(primaryUser(context));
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
        advanced.setRedirectSound(0);
        advanced.setRedirectMicrophone(ContextCompat.checkSelfPermission(context,
                Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        advanced.setRedirectSDCard(true);
        advanced.setRedirectPrinter(false);
        advanced.setRedirectCamera(false);

        Intent intent = new Intent(context, SessionActivity.class);
        intent.putExtra(SessionActivity.PARAM_BOOKMARK, bookmark);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(intent);
    }

    /**
     * The name of the container's primary user, from its /etc/passwd.
     */
    private static String primaryUser(Context context) {
        File passwd = new File(context.getFilesDir(), "trixie/etc/passwd");
        try (BufferedReader reader = new BufferedReader(new FileReader(passwd))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(":");
                if (fields.length > 2 && fields[2].equals(String.valueOf(PRIMARY_UID))) {
                    return fields[0];
                }
            }
        } catch (IOException ignored) {
            // The container is not there, or not readable: the default name.
        }
        return DEFAULT_USER;
    }
}
