package com.desktopecho.trixie;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/**
 * Battery protection: bin/trixie-battery, run as root with the app's
 * busybox, keeps the battery below the "Maximum charge" setting while the
 * app runs. It ends by itself, and the battery charges again, when the app's
 * process is gone or the setting is 100%.
 */
public class Battery {

    private Battery() {
    }

    /**
     * Android reports a battery (not a TV box or a board).
     */
    public static boolean present(Context c) {
        Intent battery = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return battery != null && battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false);
    }

    /**
     * The maximum charge, 20 to 100%; 100 is no limit.
     */
    public static int maximum(Context c) {
        try {
            return Math.max(20, Math.min(100,
                    Integer.parseInt(PrefStore.getBatteryMax(c).trim())));
        } catch (NumberFormatException e) {
            return 60;
        }
    }

    /**
     * Starts battery protection when it is on and not running yet; the script
     * itself leaves when one runs.
     */
    public static void start(Context c) {
        final Context app = c.getApplicationContext();
        if (!present(app) || maximum(app) >= 100) return;
        final String bin = PrefStore.getBinDir(app);
        new Thread(() -> {
            String script = bin + "/trixie-battery";
            RootShell.run("[ -x '" + bin + "/busybox' ] && [ -f '" + script + "' ] || exit 0; "
                    + "PATH='" + bin + "':$PATH '" + bin + "/busybox' setsid '"
                    + bin + "/busybox' sh '" + script + "' </dev/null >/dev/null 2>&1 &", 5000);
        }).start();
    }
}
