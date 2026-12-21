package com.desktopecho.trixie;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.BatteryManager;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Locale;

/**
 * Battery protection: bin/trixie-battery, run as root with the app's
 * busybox, keeps the battery between the "Minimum charge" and "Maximum
 * charge" settings while a charger is in. It is started when the device starts, when
 * the app opens or is updated and when the setting changes, and keeps running
 * while the app's process is gone. It ends by itself, and the battery charges again,
 * when the app is uninstalled or its checkbox is unchecked.
 */
public class Battery {

    private Battery() {
    }

    /**
     * Android reports a battery (not a TV box or a board), and it is not a
     * made-up one: a power supply with "test" in its name, in any case, as
     * test_battery of the kernel's test_power driver, which many TV boxes'
     * kernels have, always at 50%.
     */
    public static boolean present(Context c) {
        Intent battery = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null || !battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false))
            return false;
        // Android's word stands unless a test supply is there (where Android
        // lets apps see the power supplies) and nothing else has a charge.
        File[] supplies = new File("/sys/class/power_supply").listFiles();
        if (supplies == null) return true;
        boolean test = false;
        for (File s : supplies) {
            if (isTest(s)) test = true;
            else if (new File(s, "capacity").exists()) return true;
        }
        return !test;
    }

    private static boolean isTest(File supply) {
        return supply.getName().toLowerCase(Locale.ROOT).contains("test");
    }

    /**
     * The device's own charge limit, while it is turned on: LineageOS's
     * charging control in its limit mode (its other modes only have the
     * battery full at a set time), or the "Limit to 80%" of Pixels and of ROMs
     * with their settings. Android has no common way to ask; other makers'
     * limits are not known here.
     *
     * @return percent, or 0 when there is none, or it is off
     */
    public static int ownLimit(Context c) {
        if ("1".equals(lineage(c, "charging_control_enabled"))
                && "3".equals(lineage(c, "charging_control_mode"))) {
            int limit = 80;
            try {
                limit = Integer.parseInt(lineage(c, "charging_control_charging_limit"));
            } catch (NumberFormatException e) {
                // never set: LineageOS's own default
            }
            if (limit > 0 && limit < 100) return limit;
        }
        try {
            if (Settings.Secure.getInt(c.getContentResolver(), "charge_optimization_mode", 0) == 1)
                return 80;
        } catch (RuntimeException e) {
            // kept from apps
        }
        return 0;
    }

    /** One of LineageOS's system settings, empty where there is none. */
    private static String lineage(Context c, String name) {
        try (Cursor row = c.getContentResolver().query(
                Uri.parse("content://lineagesettings/system"), new String[]{"value"},
                "name=?", new String[]{name}, null)) {
            if (row != null && row.moveToFirst() && row.getString(0) != null)
                return row.getString(0);
        } catch (RuntimeException e) {
            // no LineageOS, or not up yet
        }
        return "";
    }

    /**
     * Battery protection's checkbox while the user has not touched it: off
     * where the device limits charging itself, so the two are not in each
     * other's way, and on again once it does not. Their choice stays.
     */
    public static void settle(Context c) {
        boolean off = PrefStore.isBatteryLeftOff(c);
        if (PrefStore.isBatterySet(c) && !off) return;
        boolean own = ownLimit(c) > 0;
        if (own == off) return;
        PrefStore.leaveBatteryOff(c, own);
    }

    /**
     * Starts battery protection when it is on and not running yet; the script
     * itself leaves when one runs.
     */
    public static void start(Context c) {
        start(c, false);
    }

    /**
     * After an update of the app: its script, which the app otherwise puts in
     * place only when it opens, is replaced by this version's first, and the
     * one running restarts as the new one.
     */
    public static void update(Context c) {
        start(c, true);
    }

    private static void start(Context c, final boolean update) {
        final Context app = c.getApplicationContext();
        if (!present(app)) return;
        settle(app);
        if (!PrefStore.isBatteryOn(app)) return;
        final String bin = PrefStore.getBinDir(app);
        new Thread(() -> {
            String script = bin + "/trixie-battery";
            if (update) refresh(app, new File(script));
            RootShell.run("[ -x '" + bin + "/busybox' ] && [ -f '" + script + "' ] || exit 0; "
                    + "PATH='" + bin + "':$PATH '" + bin + "/busybox' setsid '"
                    + bin + "/busybox' sh '" + script + "' </dev/null >/dev/null 2>&1 &", 5000);
        }).start();
    }

    /**
     * Puts this version's script in place of an older one, by a rename, so a
     * shell still reading the old one is not disturbed.
     */
    private static void refresh(Context c, File script) {
        if (!script.isFile()) return;
        try {
            byte[] now = read(c.getAssets().open("bin/all/trixie-battery"));
            if (Arrays.equals(now, read(new FileInputStream(script)))) return;
            File tmp = new File(script.getPath() + ".new");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(now);
            }
            // as the app leaves its scripts (755)
            tmp.setReadable(true, false);
            tmp.setExecutable(true, false);
            if (!tmp.renameTo(script)) tmp.delete();
        } catch (IOException e) {
            // the app puts it in place when it opens
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = i.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }
}
