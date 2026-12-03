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
