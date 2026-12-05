package com.desktopecho.trixie.receiver;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;

import java.io.File;

import androidx.core.app.NotificationCompat;

import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.R;
import com.desktopecho.trixie.RootShell;
import com.desktopecho.trixie.activity.MainActivity;

import static com.desktopecho.trixie.App.SERVICE_CHANNEL_ID;

public class ActionReceiver extends BroadcastReceiver {

    final static int NOTIFY_ID = 2;
    static long attemptTime = 0;
    static long attemptNumber = 1;

    private void showNotification(Context c, int icon, String text) {
        NotificationManager mNotificationManager = (NotificationManager) c
                .getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationCompat.Builder mBuilder = new NotificationCompat.Builder(c, SERVICE_CHANNEL_ID)
                .setSmallIcon(icon)
                .setContentTitle(c.getString(R.string.app_name))
                .setContentText(text);
        mBuilder.setWhen(0);
        mNotificationManager.notify(NOTIFY_ID, mBuilder.build());
    }

    private void hideNotification(Context c) {
        NotificationManager mNotificationManager = (NotificationManager) c
                .getSystemService(Context.NOTIFICATION_SERVICE);
        mNotificationManager.cancel(NOTIFY_ID);
    }

    // A new container's password, which its first start leaves here
    // (/etc/trixie/local) for the clipboard: readable by root only.
    private static final String PASSWORD_FILE = ".password";

    private static void copyPassword(Context c, PendingResult result) {
        final Context app = c.getApplicationContext();
        new Thread(() -> {
            String f = new File(app.getFilesDir(), PASSWORD_FILE).getAbsolutePath();
            String out = RootShell.run("if [ -s '" + f + "' ]; then cat '" + f + "'; fi; rm -f '" + f + "'",
                    10000);
            final String password = out == null ? "" : out.trim();
            new Handler(Looper.getMainLooper()).post(() -> {
                try {
                    if (password.isEmpty())
                        return;
                    ClipboardManager clipboard =
                            (ClipboardManager) app.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard == null)
                        return;
                    ClipData clip = ClipData.newPlainText(app.getString(R.string.app_name), password);
                    if (Build.VERSION.SDK_INT >= 24) {
                        // ClipDescription.EXTRA_IS_SENSITIVE: Android 13 and newer
                        // show it as dots in their own notice of the copy
                        PersistableBundle extras = new PersistableBundle();
                        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                        clip.getDescription().setExtras(extras);
                    }
                    clipboard.setPrimaryClip(clip);
                } catch (RuntimeException e) {
                    // no clipboard to be had: the password is on the console
                } finally {
                    result.finish();
                }
            });
        }).start();
    }

    @Override
    public void onReceive(final Context context, Intent intent) {
        // the container's first start: its password, from PASSWORD_FILE, on the clipboard
        if (intent.getBooleanExtra("password", false)) {
            copyPassword(context, goAsync());
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --esn "hide"
        if (intent.hasExtra("hide")) {
            hideNotification(context);
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --es "info" "Hello World!"
        if (intent.hasExtra("info")) {
            showNotification(context, android.R.drawable.ic_dialog_info, intent.getStringExtra("info"));
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --es "alert" "Hello World!"
        if (intent.hasExtra("alert")) {
            showNotification(context, android.R.drawable.ic_dialog_alert, intent.getStringExtra("alert"));
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --esn "start"
        if (intent.hasExtra("start")) {
            System.out.println("START");
            EnvUtils.execService(context, "start", "-m");
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --esn "stop"
        if (intent.hasExtra("stop")) {
            System.out.println("STOP");
            EnvUtils.execService(context, "stop", "-u");
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --esn "show"
        if (intent.hasExtra("show")) {
            if (attemptTime > System.currentTimeMillis() - 5000) {
                attemptNumber++;
            } else {
                attemptNumber = 1;
            }
            attemptTime = System.currentTimeMillis();
            if (attemptNumber >= 5) {
                attemptNumber = 1;
                Intent mainIntent = new Intent(context.getApplicationContext(), MainActivity.class);
                mainIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(mainIntent);
            }
        }
    }
}