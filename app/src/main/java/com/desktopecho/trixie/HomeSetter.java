package com.desktopecho.trixie;

import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.os.IBinder;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads and sets Android's default home app, as root, from Android 5 on,
 * where "cmd package set-home-activity" (Android 7 and newer) is missing.
 * Run by app_process from the APK (TrixieLauncher):
 *
 *   HomeSetter get             the default home app, or nothing when Android
 *                              would ask (its chooser)
 *   HomeSetter set PKG/CLASS   makes it the default home app
 *   HomeSetter leave PKG [PKG/CLASS]
 *                              makes another app than PKG the default, if
 *                              one is not already: the one given when it is
 *                              still there, else the device's own, else any;
 *                              says "set" when another app is the default
 *
 * Through the package manager's own interface (IPackageManager), which
 * root may use: replacePreferredActivity is the "Always" of Android's
 * chooser, with every home app as the set it was chosen from.
 */
public final class HomeSetter {

    private static final int MATCH_DEFAULT_ONLY = 0x00010000;
    private static final int MATCH_CATEGORY_EMPTY = 0x00100000;

    public static void main(String[] args) throws Exception {
        Object pm = packageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        if (args.length == 1 && args[0].equals("get")) {
            ResolveInfo ri = resolve(pm, home);
            if (ri != null && ri.activityInfo != null && !"android".equals(ri.activityInfo.packageName))
                System.out.println(ri.activityInfo.packageName + "/" + ri.activityInfo.name);
            return;
        }
        if (args.length == 2 && args[0].equals("set")) {
            ComponentName chosen = ComponentName.unflattenFromString(args[1]);
            if (chosen == null) throw new IllegalArgumentException(args[1]);
            set(pm, query(pm, home), chosen);
            return;
        }
        if ((args.length == 2 || args.length == 3) && args[0].equals("leave")) {
            ResolveInfo now = resolve(pm, home);
            if (now != null && now.activityInfo != null && !args[1].equals(now.activityInfo.packageName)
                    && !"android".equals(now.activityInfo.packageName)
                    && !now.activityInfo.name.contains("ResolverActivity") && now.priority >= 0) {
                // chosen in Android meanwhile
                System.out.println("set");
                return;
            }
            List<ResolveInfo> all = query(pm, home);
            ComponentName other = other(all, args[1],
                    args.length == 3 ? ComponentName.unflattenFromString(args[2]) : null);
            if (other == null) return;
            set(pm, all, other);
            now = resolve(pm, home);
            if (now != null && now.activityInfo != null
                    && other.getPackageName().equals(now.activityInfo.packageName))
                System.out.println("set");
            return;
        }
        System.err.println("usage: HomeSetter get | set PKG/CLASS | leave PKG [PKG/CLASS]");
        System.exit(2);
    }

    /** The home app to use in place of pkg, or null when there is no other. */
    private static ComponentName other(List<ResolveInfo> all, String pkg, ComponentName previous) {
        ComponentName own = null, any = null;
        for (ResolveInfo ri : all) {
            // nor Android's own stand-in for a home screen (Settings'
            // FallbackHome), which puts itself below all others
            if (ri.activityInfo == null || ri.priority < 0
                    || pkg.equals(ri.activityInfo.packageName)) continue;
            ComponentName app = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            if (app.equals(previous)) return app;
            if (any == null) any = app;
            if (own == null && ri.activityInfo.applicationInfo != null
                    && (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) own = app;
        }
        return own != null ? own : any;
    }

    private static void set(Object pm, List<ResolveInfo> all, ComponentName chosen) throws Exception {
        List<ComponentName> set = new ArrayList<>();
        int match = 0;
        for (ResolveInfo ri : all) {
            set.add(new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
            if (ri.match > match) match = ri.match;
        }
        if (!set.contains(chosen)) set.add(chosen);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_HOME);
        filter.addCategory(Intent.CATEGORY_DEFAULT);
        Method m = pm.getClass().getMethod("replacePreferredActivity", IntentFilter.class, int.class,
                ComponentName[].class, ComponentName.class, int.class);
        m.invoke(pm, filter, match != 0 ? match : MATCH_CATEGORY_EMPTY,
                set.toArray(new ComponentName[0]), chosen, 0);
    }

    private static Object packageManager() throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "package");
        return Class.forName("android.content.pm.IPackageManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    private static ResolveInfo resolve(Object pm, Intent intent) throws Exception {
        for (Method m : pm.getClass().getMethods()) {
            if (!m.getName().equals("resolveIntent")) continue;
            Class<?>[] p = m.getParameterTypes();
            // (Intent, String type, int/long flags, int userId)
            if (p.length == 4 && p[0] == Intent.class) {
                Object flags = p[2] == long.class ? (Object) (long) MATCH_DEFAULT_ONLY : (Object) MATCH_DEFAULT_ONLY;
                return (ResolveInfo) m.invoke(pm, intent, null, flags, 0);
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static List<ResolveInfo> query(Object pm, Intent intent) throws Exception {
        for (Method m : pm.getClass().getMethods()) {
            if (!m.getName().equals("queryIntentActivities")) continue;
            Class<?>[] p = m.getParameterTypes();
            if (p.length == 4 && p[0] == Intent.class) {
                Object flags = p[2] == long.class ? (Object) (long) MATCH_DEFAULT_ONLY : (Object) MATCH_DEFAULT_ONLY;
                Object r = m.invoke(pm, intent, null, flags, 0);
                // a List before Android 7, a ParceledListSlice from it on
                if (r instanceof List) return (List<ResolveInfo>) r;
                return (List<ResolveInfo>) r.getClass().getMethod("getList").invoke(r);
            }
        }
        return new ArrayList<>();
    }
}
