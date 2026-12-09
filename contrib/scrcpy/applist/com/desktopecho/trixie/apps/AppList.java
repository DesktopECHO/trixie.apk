package com.desktopecho.trixie.apps;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Run by app_process as root: prints "PACKAGE<TAB>LABEL" for every app with a
 * launcher activity, as Android's launcher names it, and writes its launcher
 * icon to OUTDIR/PACKAGE.png at SIZE pixels.
 *
 * Usage: AppList OUTDIR [SIZE]
 */
public final class AppList {
    private AppList() {
    }

    private static Context systemContext() throws Exception {
        Looper.prepareMainLooper();
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        Object thread = activityThread.getMethod("systemMain").invoke(null);
        return (Context) activityThread.getMethod("getSystemContext").invoke(thread);
    }

    private static void writeIcon(Drawable icon, int size, File out) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        icon.setBounds(0, 0, size, size);
        icon.draw(canvas);
        File tmp = new File(out.getPath() + ".new");
        try (OutputStream os = new FileOutputStream(tmp)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, os);
        }
        if (!tmp.renameTo(out)) {
            throw new Exception("cannot rename " + tmp);
        }
    }

    public static void main(String... args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "/data/local/tmp/trixie-android-icons");
        int size = args.length > 1 ? Integer.parseInt(args[1]) : 192;
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new Exception("cannot create " + dir);
        }

        PackageManager pm = systemContext().getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL);

        Set<String> seen = new HashSet<>();
        StringBuilder sb = new StringBuilder();
        for (ResolveInfo info : infos) {
            String pkg = info.activityInfo.packageName;
            if (!seen.add(pkg)) {
                continue;
            }
            String label = String.valueOf(info.loadLabel(pm)).replaceAll("[\\t\\r\\n]+", " ").trim();
            try {
                writeIcon(info.loadIcon(pm), size, new File(dir, pkg + ".png"));
            } catch (Exception e) {
                System.err.println(pkg + ": no icon: " + e);
            }
            sb.append(pkg).append('\t').append(label).append('\n');
        }
        System.out.print(sb);
        System.out.flush();
        // ActivityThread.systemMain() leaves threads running
        System.exit(0);
    }
}
