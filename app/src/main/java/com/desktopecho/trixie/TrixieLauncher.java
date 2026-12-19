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
 * launcher. Trixie.apk Launcher in automatic start also makes it
 * the default one, as root (HomeSetter, from Android 5 on), so Android does
 * not ask, and notes the home app it replaces, which becomes the default
 * again when another start option is chosen or automatic start is turned
 * off. With none noted, or one that is gone, it is the device's own.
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

    /** Whether the app is Android's home screen: as automatic start says, or picked in Android. */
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

    // What changes the default home app, one after the other: an app chosen
    // just after the launcher was turned off is set after the one it replaced
    private static final java.util.concurrent.ExecutorService changes =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /**
     * Sets automatic start, and does what it says. Server or Desktop chosen
     * while the app is the default home without the launcher being on, as
     * when its storage was cleared, gives the home screen back too.
     *
     * @param mode  what it starts (PrefStore.AUTOSTART_...)
     * @param delay seconds from Android's boot
     */
    public static void setAutostart(Context c, boolean on, String mode, int delay) {
        boolean was = PrefStore.isTrixieLauncher(c);
        boolean chosen = on && (!PrefStore.isAutostart(c) || !mode.equals(PrefStore.getAutostartMode(c)));
        PrefStore.setAutostart(c, on, mode, delay);
        autostartChanged(c, was || chosen && isHome(c) && !PrefStore.isTrixieLauncher(c));
    }

    /**
     * Automatic start was changed: the container starts with Android
     * (BootReceiver) or not, and the app is the default home or not.
     *
     * @param was whether the launcher was on before
     */
    public static void autostartChanged(Context c, boolean was) {
        PrefStore.dumpSettings(c);
        PrefStore.applyAutostart(c);
        boolean on = PrefStore.isTrixieLauncher(c);
        // the tricerasplash is shown with it alone
        com.freerdp.freerdpcore.presentation.Tricerasplash.setWanted(on);
        if (on != was) apply(c, on);
    }

    /**
     * Makes another app Android's home screen and shows it. Where that
     * cannot be done as root, Android's own question is opened.
     */
    static void choose(final Context context, final ComponentName home) {
        final Context c = context.getApplicationContext();
        changes.execute(() -> {
            String done = RootShell.run(setter(c) + "set " + home.flattenToString()
                    + " >/dev/null 2>&1 && echo set; true", 10000);
            android.content.Intent show = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_HOME)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (done != null && done.contains("set")) show.setComponent(home);
            else show = new android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                c.startActivity(show);
            } catch (RuntimeException e) {
                // Android without that screen, or an app that does not let itself be opened
                c.startActivity(new android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_HOME)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        });
    }

    /**
     * The app was updated. Older Androids forget the default home app when
     * they look for it while it is being replaced, and ask which to use:
     * this app is it again, where it is the launcher and there is no
     * default. One chosen in Android meanwhile stays.
     *
     * @param done run at the end, in another thread
     */
    public static void updated(final Context context, final Runnable done) {
        final Context c = context.getApplicationContext();
        changes.execute(() -> {
            try {
                if (!PrefStore.isTrixieLauncher(c)) return;
                android.content.Intent home = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_HOME);
                android.content.pm.ResolveInfo now = c.getPackageManager().resolveActivity(home,
                        PackageManager.MATCH_DEFAULT_ONLY);
                // Android's own chooser: no default
                if (now == null || now.activityInfo == null
                        || !"android".equals(now.activityInfo.packageName)) return;
                String set = RootShell.run(setter(c) + "set " + c.getPackageName() + "/" + ALIAS
                        + " >/dev/null 2>&1 && echo set; true", 10000);
                // in place of the question, which may be on the screen
                if (set != null && set.contains("set"))
                    RootShell.run("case \"$(dumpsys window windows 2>/dev/null | grep mCurrentFocus)\" in "
                            + "*ResolverActivity*) input keyevent 3 ;; esac; true", 10000);
            } catch (RuntimeException e) {
                // the question stays
            } finally {
                done.run();
            }
        });
    }

    private static void apply(final Context c, final boolean on) {
        final String pkg = c.getPackageName();
        final String ours = pkg + "/" + ALIAS;
        final String saved = PrefStore.getEnvDir(c) + "/home.previous";
        final android.content.pm.PackageManager pm = c.getPackageManager();
        final String setter = setter(c);
        changes.execute(() -> {
            if (on) {
                // The home app Android uses now. Neither this app nor
                // Android's chooser is kept.
                RootShell.run("prev=$(" + setter + "get 2>/dev/null); "
                        + "case \"$prev\" in " + pkg + "/*|android/*|*ResolverActivity*) ;; "
                        + "*/*) echo \"$prev\" > \"" + saved + "\" ;; esac; true", 10000);
                RootShell.run(setter + "set " + ours + " >/dev/null 2>&1; true", 10000);
            } else {
                // The home app it replaced is the default again, or another
                // one when none was noted or it is gone. Where that cannot
                // be done the app stops being the default, and Android asks:
                // an app may forget what Android prefers it for, and from
                // Android 10 on the default home is also a role.
                String back = RootShell.run("prev=$(cat \"" + saved + "\" 2>/dev/null); rm -f \"" + saved + "\"; "
                        + "set -- " + pkg + " $prev; "
                        + "if [ \"$(" + setter + "leave \"$@\" 2>/dev/null)\" = set ]; then echo set; "
                        + "else cmd role remove-role-holder --user 0 android.app.role.HOME " + pkg
                        + " >/dev/null 2>&1; fi; true", 10000);
                if (back == null || !back.contains("set"))
                    pm.clearPackagePreferredActivities(pkg);
            }
        });
    }
}
