package com.desktopecho.trixie;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.core.app.JobIntentService;

public class ExecService extends JobIntentService {

    public static final int JOB_ID = 1;

    // How many starts, stops and installs of the container are waiting or
    // under way: the main screen's START and STOP are grey meanwhile.
    private static final java.util.concurrent.atomic.AtomicInteger changing =
            new java.util.concurrent.atomic.AtomicInteger();

    public static boolean isChanging() {
        return changing.get() > 0;
    }

    private static boolean changes(String cmd) {
        return "start".equals(cmd) || "stop".equals(cmd) || "deploy".equals(cmd) || "power".equals(cmd);
    }

    public static void enqueueWork(Context context, Intent work) {
        // counted from here, not from when the work is taken up
        if (changes(work.getStringExtra("cmd"))) changing.incrementAndGet();
        enqueueWork(context, ExecService.class, JOB_ID, work);
    }

    // One start of the container at a time: at boot the boot receiver and
    // Trixie Launcher's home screen both start it, and two at once would
    // mount and start it twice. A start asked for while one runs is left
    // out, as that one starts everything. Other commands, as stop, never
    // wait for a start, which can take a minute.
    private static final java.util.concurrent.atomic.AtomicBoolean starting =
            new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    protected void onHandleWork(@NonNull Intent intent) {
        final String cmd = intent.getStringExtra("cmd");
        final String args = intent.getStringExtra("args");
        final int delay = intent.getIntExtra("delay", 0);

        Thread thread = new Thread(() -> {
          try {
            try {
                if (delay > 0) {
                    Thread.sleep(delay * 1000L);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            switch (cmd) {
                case "telnetd":
                    EnvUtils.telnetd(getBaseContext(), args);
                    break;
                case "deploy":
                    PrefStore.showNotification(getBaseContext(), null);
                    // After successful deployment, start the debian instance,
                    // in the same root shell
                    EnvUtils.cli(getApplicationContext(), cmd, args, "start", "-m");
                    break;
                case "start":
                    if (!starting.compareAndSet(false, true))
                        break;
                    try {
                        PrefStore.showNotification(getBaseContext(), null);
                        EnvUtils.cli(getApplicationContext(), cmd, args);
                    } finally {
                        starting.set(false);
                    }
                    break;
                case "power":
                    // The container stops as at STOP, then Android powers off
                    // or restarts, asked as its own power menu asks: the
                    // request every version takes, then, for power-off, the
                    // activity itself where the request does not start it.
                    // Whether or not the stop went well: Android goes down
                    // either way, and ends what is left.
                    EnvUtils.cli(getApplicationContext(), "stop", "-u");
                    if ("restart".equals(args))
                        RootShell.run("am start -a android.intent.action.REBOOT >/dev/null 2>&1; true", 20000);
                    else
                        RootShell.run("am start -a com.android.internal.intent.action.REQUEST_SHUTDOWN >/dev/null 2>&1; "
                                + "am start -n android/com.android.internal.app.ShutdownActivity >/dev/null 2>&1; true",
                                20000);
                    break;
                default:
                    PrefStore.showNotification(getBaseContext(), null);
                    EnvUtils.cli(getApplicationContext(), cmd, args);
            }
          } finally {
            if (changes(cmd)) changing.decrementAndGet();
          }
        });
        thread.start();
    }
}
