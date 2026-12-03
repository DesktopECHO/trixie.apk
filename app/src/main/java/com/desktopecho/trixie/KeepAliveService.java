package com.desktopecho.trixie;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import androidx.core.content.ContextCompat;

/**
 * Keeps Trixie running while it is not on screen.
 * <p>
 * A foreground service: Android stops an app's process once nothing of it is
 * on screen, unless a service of the app with a notification runs. It runs
 * from the first time the app is opened, or from the autostart after the
 * device starts, until "Exit". It holds the wake lock and the Wi-Fi lock of
 * the settings, for as long as it runs and not for a fixed time. Android
 * starts it again by itself should the process be stopped all the same.
 */
public class KeepAliveService extends Service {

    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private WifiManager.MulticastLock multicastLock;
    private SoundPlayer soundPlayer;

    /**
     * Start the service, or have a running one read the settings again.
     *
     * @param c context
     */
    public static void start(Context c) {
        Intent service = new Intent(c.getApplicationContext(), KeepAliveService.class);
        try {
            ContextCompat.startForegroundService(c.getApplicationContext(), service);
        } catch (RuntimeException e) {
            // Android refused to start a service now. The next time the app
            // is opened starts it.
        }
    }

    /**
     * Stop the service and take its notification away.
     *
     * @param c context
     */
    public static void stop(Context c) {
        c.getApplicationContext().stopService(
                new Intent(c.getApplicationContext(), KeepAliveService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        // Android 8 and newer stop an app whose service, started as a
        // foreground service, does not show its notification within seconds.
        foreground();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        foreground();
        locks();
        // The container's sound, AirPlay for one, plays through the app.
        if (soundPlayer == null) soundPlayer = new SoundPlayer(this);
        soundPlayer.start();
        // Sticky: Android starts the service again, with no intent, after it
        // had to stop the process.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        if (soundPlayer != null) soundPlayer.stop();
        soundPlayer = null;
        release();
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void foreground() {
        try {
            startForeground(PrefStore.NOTIFY_ID, PrefStore.buildNotification(this, null));
        } catch (RuntimeException e) {
            // Without the notification the service still runs and holds the
            // locks, as an ordinary service.
        }
    }

    /**
     * Hold or release the locks, as the settings say.
     */
    private void locks() {
        try {
            if (wakeLock == null) {
                PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
                if (powerManager != null) {
                    wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                            getPackageName() + ":keepalive");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null) {
                if (PrefStore.isWakeLock(this)) {
                    if (!wakeLock.isHeld()) wakeLock.acquire();
                } else if (wakeLock.isHeld()) {
                    wakeLock.release();
                }
            }
        } catch (RuntimeException e) {
            // no wake lock on this device
        }

        try {
            if (wifiLock == null) {
                WifiManager wifiManager = (WifiManager) getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wifiManager != null) {
                    // WIFI_MODE_FULL does nothing on Android 10 and newer.
                    int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL;
                    wifiLock = wifiManager.createWifiLock(mode, getPackageName());
                    wifiLock.setReferenceCounted(false);
                }
            }
            if (wifiLock != null) {
                if (PrefStore.isWifiLock(this)) {
                    if (!wifiLock.isHeld()) wifiLock.acquire();
                } else if (wifiLock.isHeld()) {
                    wifiLock.release();
                }
            }
        } catch (RuntimeException e) {
            // no Wi-Fi on this device
        }

        // With the screen off, Wi-Fi drops what is sent to everyone on the
        // network unless an app asks for it. The container's services are
        // found that way (Avahi: AirPlay, the host name), so ask for it for
        // as long as the Wi-Fi lock is wanted.
        try {
            if (multicastLock == null) {
                WifiManager wifiManager = (WifiManager) getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wifiManager != null) {
                    multicastLock = wifiManager.createMulticastLock(getPackageName());
                    multicastLock.setReferenceCounted(false);
                }
            }
            if (multicastLock != null) {
                if (PrefStore.isWifiLock(this)) {
                    if (!multicastLock.isHeld()) multicastLock.acquire();
                } else if (multicastLock.isHeld()) {
                    multicastLock.release();
                }
            }
        } catch (RuntimeException e) {
            // not allowed, or no Wi-Fi on this device
        }
    }

    private void release() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (RuntimeException e) {
            // already released
        }
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        } catch (RuntimeException e) {
            // already released
        }
        try {
            if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        } catch (RuntimeException e) {
            // already released
        }
    }
}
