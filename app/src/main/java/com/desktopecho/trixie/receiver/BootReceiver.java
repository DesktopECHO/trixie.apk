package com.desktopecho.trixie.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.desktopecho.trixie.Battery;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.PrefStore;

public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(final Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;

        int delay = PrefStore.getAutostartDelay(context);

        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED:
                // at once: a device on its charger must not charge past the
                // limit while it waits for the container
                Battery.start(context);
                EnvUtils.execServices(context, new String[]{"telnetd"}, "start", delay);
                // what it does with the desktop, as App settings' Automatic
                // start says: opens it (Trixie.apk Launcher), warms its session up
                // (Desktop) or leaves it (Server). Not when the container
                // runs by then (-k): Home, as the launcher, may have started
                // it during the delay, and a start of a running container
                // stops it first.
                EnvUtils.execService(context, "start", "-m -k -d " + PrefStore.getBootDesktop(context), delay);
                break;
            case Intent.ACTION_SHUTDOWN:
                EnvUtils.execService(context, "stop", "-u", delay);
                EnvUtils.execServices(context, new String[]{"telnetd"}, "stop", delay);
                break;
        }
    }
}
