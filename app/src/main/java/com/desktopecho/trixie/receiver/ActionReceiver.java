package com.desktopecho.trixie.receiver;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.R;

import static com.desktopecho.trixie.App.SERVICE_CHANNEL_ID;

public class ActionReceiver extends BroadcastReceiver {

    final static int NOTIFY_ID = 2;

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

    @Override
    public void onReceive(final Context context, Intent intent) {
        // The desktop's power-off and restart buttons (the container's
        // trixie-power): the container is stopped as STOP stops it, every
        // service in turn, and then Android powers off or restarts.
        // am broadcast -n .../.receiver.ActionReceiver -a ...BROADCAST_ACTION --es power off|restart
        if (intent.hasExtra("power")) {
            String how = intent.getStringExtra("power");
            if ("off".equals(how) || "restart".equals(how)) {
                // the console starts empty, and the stop's lines show on the
                // tricerasplash, as the start's do, until Android goes down
                com.desktopecho.trixie.Logger.clear(context);
                // with Trixie.apk Launcher only, as every tricerasplash
                if (com.freerdp.freerdpcore.presentation.Tricerasplash.isWanted())
                    com.desktopecho.trixie.activity.PowerActivity.show(context);
                // the desktop goes at once, not as xrdp stops under it
                com.freerdp.freerdpcore.presentation.SessionActivity.closeForPower();
                EnvUtils.execService(context, "power", how);
            }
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
            EnvUtils.execService(context, "start", "-m -d " + PrefStore.getStartDesktop(context));
            return;
        }
        // am broadcast -a com.desktopecho.trixie.BROADCAST_ACTION --user 0 --esn "stop"
        if (intent.hasExtra("stop")) {
            System.out.println("STOP");
            EnvUtils.execService(context, "stop", "-u");
            return;
        }
    }
}