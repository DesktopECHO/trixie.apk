package com.desktopecho.trixie;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.os.Build;

import com.freerdp.freerdpcore.presentation.ApplicationSettingsActivity;

public class App extends Application {

    public static final String SERVICE_CHANNEL_ID = "SERVICE_CHANNEL";

    @Override
    public void onCreate() {
        super.onCreate();

        // Create notification channels for Oreo and newer
        createNotificationChannels();

        // automatic start as earlier versions kept it
        PrefStore.migrateAutostart(this);
        PrefStore.migrateAutostartDelay(this);

        // the tricerasplash is shown only with Trixie.apk Launcher
        com.freerdp.freerdpcore.presentation.Tricerasplash.setWanted(PrefStore.isTrixieLauncher(this));

        // The Status screen's graphs have their last five minutes when it
        // opens: sampled from now on (StatsHistory)
        StatsHistory.start(this);

        // The desktop's guard of Android's bars asks the app's one root
        // shell: no su, and no message of the root manager, of its own.
        com.freerdp.freerdpcore.presentation.BarGuard.root =
                lines -> RootShell.runHere(lines, 10000) != null;
        // The app's icon is always in Android's launcher: Stealth mode, which
        // could hide it, is gone, and an icon it hid comes back.
        getPackageManager().setComponentEnabledSetting(
                new android.content.ComponentName(this, getPackageName() + ".Launcher"),
                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                android.content.pm.PackageManager.DONT_KILL_APP);
        // The app is one of Android's home apps (Trixie Launcher)
        TrixieLauncher.register(this);
        com.freerdp.freerdpcore.presentation.Tricerasplash.setConsoleSize(PrefStore.getFontSize(this));

        // The desktop viewer's theme, light or dark
        ApplicationSettingsActivity.applyNightMode(this);
    }

    private void createNotificationChannels() {
        // Create the NotificationChannel, but only on API 26+ because
        // the NotificationChannel class is new and not in the support library
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            CharSequence name = getString(R.string.service_notification_channel_name);
            String description = getString(R.string.service_notification_channel_description);
            int importance = NotificationManager.IMPORTANCE_LOW;
            NotificationChannel channel = new NotificationChannel(SERVICE_CHANNEL_ID, name, importance);
            channel.setDescription(description);
            // Register the channel with the system; you can't change the importance
            // or other notification behaviors after this
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            notificationManager.createNotificationChannel(channel);
        }

    }
}
