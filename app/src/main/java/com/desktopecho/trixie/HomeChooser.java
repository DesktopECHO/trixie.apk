package com.desktopecho.trixie;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;

import com.desktopecho.trixie.activity.MainActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * The way out of automatic start: volume down held while the app starts
 * turns it off, and asks which app is Android's home screen. A device whose
 * home screen is the desktop is no longer bound to it then, also when the
 * desktop does not come up.
 *
 * Whether the button is held is read in two ways, as either can be missing:
 * from the kernel, as root (held()), also with no screen of the app's; and
 * from the repeats Android sends the screen in front while a key is held
 * (the activities' dispatchKeyEvent), also before there is root.
 */
public final class HomeChooser {

    /** MainActivity's extra: ask for the home screen. */
    public static final String EXTRA = "choose_home";

    // From the moment the button was seen until the question is answered:
    // a container that was starting by then does not open its desktop over it
    private static volatile boolean asking;

    private HomeChooser() {
    }

    public static boolean isAsking() {
        return asking;
    }

    /**
     * Whether volume down is held now: getevent -p lists the keys of every
     * input device and puts a * after those that are down; 0072 is
     * KEY_VOLUMEDOWN. Waits for the root shell.
     */
    public static boolean held() {
        String keys = RootShell.run("getevent -p 2>/dev/null; true", 5000);
        return keys != null && keys.contains(" 0072*");
    }

    /** Turns automatic start off; what it starts and the delay are kept. */
    public static void turnOff(Context c) {
        asking = true;
        TrixieLauncher.setAutostart(c.getApplicationContext(), false, PrefStore.getAutostartMode(c),
                PrefStore.getAutostartDelay(c));
    }

    /** Turns automatic start off and has the app's screen ask, from one of its other activities. */
    public static void turnOffAndAsk(Activity from) {
        turnOff(from);
        from.startActivity(new Intent(from, MainActivity.class)
                // over nothing else of the app's
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA, true));
    }

    /**
     * The same where no screen of the app's is in front, as at boot: from
     * Android 10 on only root may open one then.
     */
    static void turnOffAndAsk(Context c) {
        turnOff(c);
        RootShell.run("am start --activity-clear-top -n " + c.getPackageName() + "/" + MainActivity.class.getName()
                + " --ez " + EXTRA + " true >/dev/null 2>&1; true", 20000);
    }

    private static AlertDialog shown;

    /** Asks which app is Android's home screen. */
    public static void ask(final Activity a) {
        if (shown != null && shown.isShowing()) return;
        asking = true;
        final PackageManager pm = a.getPackageManager();
        final List<ResolveInfo> homes = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            // not this app, nor Android's own stand-in for a home screen
            // (Settings' FallbackHome), which puts itself below all others
            if (ri.activityInfo == null || ri.priority < 0
                    || a.getPackageName().equals(ri.activityInfo.packageName)) continue;
            homes.add(ri);
        }
        final float dp = a.getResources().getDisplayMetrics().density;
        final int side = (int) (24 * dp);
        ListView list = new ListView(a);
        list.setDivider(null);
        TextView message = new TextView(a);
        message.setText(homes.isEmpty() ? R.string.message_choose_home_none : R.string.message_choose_home);
        message.setPadding(side, (int) (12 * dp), side, (int) (12 * dp));
        list.addHeaderView(message, null, false);
        list.setAdapter(new ArrayAdapter<ResolveInfo>(a, android.R.layout.simple_list_item_1, homes) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                TextView row = (TextView) super.getView(position, convertView, parent);
                ResolveInfo ri = homes.get(position);
                android.graphics.drawable.Drawable icon = ri.loadIcon(pm);
                int size = (int) (36 * dp);
                icon.setBounds(0, 0, size, size);
                row.setText(ri.loadLabel(pm));
                row.setCompoundDrawablesRelative(icon, null, null, null);
                row.setCompoundDrawablePadding((int) (16 * dp));
                row.setPadding(side, 0, side, 0);
                row.setMinHeight((int) (56 * dp));
                return row;
            }
        });
        final AlertDialog dialog = new AlertDialog.Builder(a)
                .setTitle(R.string.title_choose_home)
                .setView(list)
                .setNegativeButton(android.R.string.cancel, (d, id) -> d.cancel())
                .create();
        dialog.setCanceledOnTouchOutside(false);
        list.setOnItemClickListener((parent, view, position, id) -> {
            ResolveInfo ri = homes.get(position - 1);
            dialog.dismiss();
            TrixieLauncher.choose(a, new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name));
        });
        // the button still held does not turn the sound down meanwhile
        dialog.setOnKeyListener((d, key, event) -> key == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                && event.getRepeatCount() > 0);
        dialog.setOnDismissListener(d -> {
            asking = false;
            shown = null;
        });
        shown = dialog;
        dialog.show();
        // A list longer than the screen is high takes nothing from the
        // button below it: its 48dp and the row's padding (DialogButtons)
        View buttons = dialog.findViewById(androidx.appcompat.R.id.buttonPanel);
        if (buttons != null) buttons.setMinimumHeight((int) (70 * dp + 1));
    }

    /**
     * The screen that asks is going, and its question with it. A screen made
     * again, as when the device turns, asks again.
     */
    public static void leave(Activity a) {
        if (shown == null || !shown.isShowing()) return;
        if (a.isChangingConfigurations()) a.getIntent().putExtra(EXTRA, true);
        shown.dismiss();
    }
}
