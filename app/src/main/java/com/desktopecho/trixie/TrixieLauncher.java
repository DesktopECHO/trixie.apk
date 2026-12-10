package com.desktopecho.trixie;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;

/**
 * Trixie Launcher: the app as Android's home screen. Android then opens it
 * at every boot and at every press of Home, and it opens the desktop,
 * starting the container first when it is not running
 * (activity/HomeActivity).
 *
 * The home screen is an activity alias, ".HomeLauncher", off in the
 * manifest and turned on at the app's first start (register), so the app
 * is one of Android's home apps: it is in Android's list of them (Settings,
 * Default apps, Home app) and in the chooser Android shows at Home while
 * none is the default. A new home app makes Android forget its default
 * and ask; as root, register makes the home app that was the default the
 * default again, so nothing changes for a user who does not want the
 * launcher. The launcher's checkbox also makes it
 * the default one, as root (HomeSetter, from Android 5 on), so Android does
 * not ask, and notes the home app it replaces, which becomes the default
 * again when the checkbox is cleared. With none noted, Android is left
 * without a default, and asks.
 *
 * As home it changes nothing in the desktop's client: the navigation bar is
 * hidden there as anywhere ("Hide navigation bar"), and a swipe from the
 * screen's edge shows it for a moment, Home (the desktop's menu) and Back
 * with it.
 */
public class TrixieLauncher {

    public static final String ALIAS = ".HomeLauncher";

    public static ComponentName component(Context c) {
        return new ComponentName(c.getPackageName(), c.getPackageName() + ALIAS);
    }

    /**
     * Makes the app one of Android's home apps: turns the alias on, once.
     * The home app that is the default stays the default, where Android
     * would forget it as a new one appears.
     */
    public static void register(final Context c) {
        final PackageManager pm = c.getPackageManager();
        final ComponentName alias = component(c);
        if (pm.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            return;
        final String pkg = c.getPackageName();
        final String setter = setter(c);
        new Thread(() -> {
            String prev = RootShell.run(setter + "get 2>/dev/null; true", 10000);
            pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            prev = prev == null ? "" : prev.trim();
            if (PrefStore.isTrixieLauncher(c))
                RootShell.run(setter + "set " + pkg + "/" + ALIAS + " >/dev/null 2>&1; true", 10000);
            else if (prev.matches("[A-Za-z0-9._]+/[A-Za-z0-9._$]+") && !prev.startsWith("android/")
                    && !prev.startsWith(pkg + "/") && !prev.contains("ResolverActivity"))
                RootShell.run(setter + "set " + prev + " >/dev/null 2>&1; true", 10000);
        }).start();
    }

    // HomeSetter, run as root from the APK
    private static String setter(Context c) {
        return "CLASSPATH=\"" + c.getApplicationInfo().sourceDir
                + "\" app_process /system/bin " + HomeSetter.class.getName() + " ";
    }

    /** Whether the app is Android's home screen: its checkbox, or picked in Android. */
    public static boolean isHome(Context c) {
        if (PrefStore.isTrixieLauncher(c)) return true;
        try {
            android.content.pm.ResolveInfo ri = c.getPackageManager().resolveActivity(
                    new android.content.Intent(android.content.Intent.ACTION_MAIN)
                            .addCategory(android.content.Intent.CATEGORY_HOME),
                    PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null
                    && c.getPackageName().equals(ri.activityInfo.packageName);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Turns the launcher on or off, as its checkbox says: the setting and
     * the default home. The container starts at Android's boot
     * (BootReceiver), and its start hook opens the desktop.
     */
    public static void set(final Context c, final boolean on) {
        if (PrefStore.isTrixieLauncher(c) != on)
            PrefStore.setTrixieLauncher(c, on);
        // the container starts with Android, and opens the desktop
        PrefStore.applyAutostart(c);
        // and the tricerasplash is shown with it alone
        com.freerdp.freerdpcore.presentation.Tricerasplash.setWanted(on);
        apply(c, on);
    }

    private static void apply(final Context c, final boolean on) {
        final String pkg = c.getPackageName();
        final String ours = pkg + "/" + ALIAS;
        final String saved = PrefStore.getEnvDir(c) + "/home.previous";
        final android.content.pm.PackageManager pm = c.getPackageManager();
        final String setter = setter(c);
        new Thread(() -> {
            if (on) {
                // The home app Android uses now. Neither this app nor
                // Android's chooser is kept.
                RootShell.run("prev=$(" + setter + "get 2>/dev/null); "
                        + "case \"$prev\" in " + pkg + "/*|android/*|*ResolverActivity*) ;; "
                        + "*/*) echo \"$prev\" > \"" + saved + "\" ;; esac; true", 10000);
                RootShell.run(setter + "set " + ours + " >/dev/null 2>&1; true", 10000);
            } else {
                // The home app it replaced is the default again. With none
                // noted the app stops being the default, and Android asks:
                // an app may forget what Android prefers it for, and from
                // Android 10 on the default home is also a role.
                String back = RootShell.run("prev=$(cat \"" + saved + "\" 2>/dev/null); rm -f \"" + saved + "\"; "
                        + "if [ -n \"$prev\" ] && " + setter + "set \"$prev\" >/dev/null 2>&1; then echo set; "
                        + "else cmd role remove-role-holder --user 0 android.app.role.HOME " + pkg
                        + " >/dev/null 2>&1; fi; true", 10000);
                if (back == null || !back.contains("set"))
                    pm.clearPackagePreferredActivities(pkg);
            }
        }).start();
    }
}
