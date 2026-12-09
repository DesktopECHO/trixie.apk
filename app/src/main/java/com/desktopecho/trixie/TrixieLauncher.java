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
 * manifest and turned on here. As root the app also makes it the default
 * home (HomeSetter, from Android 5 on), so Android does not ask, and notes
 * the home app it replaces, which becomes the default again when the
 * launcher is turned off.
 *
 * While it is on, nothing hides Android's navigation bar: the desktop
 * keeps it in view whatever "Hide navigation bar" says, and the overlay that
 * takes the bar's strip from under the keyboard (NoImeBar) is off, so Home
 * (the desktop's menu) and Back are always there.
 */
public class TrixieLauncher {

    public static final String ALIAS = ".HomeLauncher";

    public static ComponentName component(Context c) {
        return new ComponentName(c.getPackageName(), c.getPackageName() + ALIAS);
    }

    /**
     * Turns the launcher on or off, as its checkbox says: the setting, the
     * alias and the default home. On also turns Desktop autostart on, which
     * the launcher needs: the container's start hook opens the desktop.
     */
    public static void set(final Context c, final boolean on) {
        if (PrefStore.isTrixieLauncher(c) != on)
            PrefStore.setTrixieLauncher(c, on);
        if (on && !PrefStore.isDesktopAutostart(c))
            PrefStore.setDesktopAutostart(c, true);
        // the container starts with Android, which opens the desktop
        if (on && !PrefStore.isAutostart(c))
            PrefStore.setAutostart(c, true);
        apply(c, on);
    }

    private static void apply(final Context c, final boolean on) {
        // the navigation bar stays in view while it is on: Home and Back
        com.freerdp.freerdpcore.presentation.ApplicationSettingsActivity.setKeepNavigationBar(on);
        final String pkg = c.getPackageName();
        final String ours = pkg + "/" + ALIAS;
        final String saved = PrefStore.getEnvDir(c) + "/home.previous";
        final android.content.pm.PackageManager pm = c.getPackageManager();
        final String setter = "CLASSPATH=\"" + c.getApplicationInfo().sourceDir
                + "\" app_process /system/bin " + HomeSetter.class.getName() + " ";
        final ComponentName alias = component(c);
        new Thread(() -> {
            if (on) {
                // The home app Android uses now, read before the alias is
                // turned on, when Android would answer with its chooser.
                // Neither this app nor the chooser is kept.
                RootShell.run("prev=$(" + setter + "get 2>/dev/null); "
                        + "case \"$prev\" in " + pkg + "/*|android/*|*ResolverActivity*) ;; "
                        + "*/*) echo \"$prev\" > \"" + saved + "\" ;; esac; true", 10000);
                pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP);
                RootShell.run(setter + "set " + ours + " >/dev/null 2>&1; true", 10000);
            } else {
                pm.setComponentEnabledSetting(alias, PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
                RootShell.run("prev=$(cat \"" + saved + "\" 2>/dev/null); "
                        + "if [ -n \"$prev\" ]; then " + setter + "set \"$prev\" >/dev/null 2>&1; fi; "
                        + "rm -f \"" + saved + "\"; true", 10000);
            }
        }).start();
    }
}
