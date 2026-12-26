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
        return "start".equals(cmd) || "stop".equals(cmd) || "deploy".equals(cmd) || "power".equals(cmd)
                || "restart".equals(cmd);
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

    /** How long the splash keeps the console's lines after a start, at most. */
    private static final long CONSOLE_KEPT_MS = 20000;

    // A stop of the container starts with an empty console, wherever it was
    // asked for (the app's button, the notification, the desktop's power
    // question, a restart): what it prints starts at the top, on the app's
    // screen and on the tricerasplash.
    private void clearConsole() {
        Logger.clear(getApplicationContext());
        com.desktopecho.trixie.activity.MainActivity.showLog("");
    }

    /** Whether the container is being started now. */
    public static boolean isStarting() {
        return starting.get();
    }

    @Override
    protected void onHandleWork(@NonNull Intent intent) {
        final String cmd = intent.getStringExtra("cmd");
        final String args = intent.getStringExtra("args");
        final int delay = intent.getIntExtra("delay", 0);

        Thread thread = new Thread(() -> {
          try {
            // the start at Android's boot (BootReceiver): volume down held
            // turns automatic start off. With the launcher its own screen
            // looks (HomeActivity).
            final boolean boot = "start".equals(cmd) && args != null && args.contains("-k");
            if (boot && !PrefStore.isTrixieLauncher(getApplicationContext()) && HomeChooser.held())
                HomeChooser.turnOffAndAsk(getApplicationContext());

            try {
                if (delay > 0) {
                    Thread.sleep(delay * 1000L);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            // turned off since Android's boot
            if (boot && !PrefStore.isAutostart(getApplicationContext())) return;

            // this version's scripts, if the app was updated and its screen
            // has not been opened since; not for the update's own stop of
            // telnetd, which comes from the update
            if (!"telnetd".equals(cmd))
                EnvUtils.updateEnvIfOld(getApplicationContext());

            switch (cmd) {
                case "update":
                    // only the update above (UpdateReceiver)
                    break;
                case "telnetd":
                    EnvUtils.telnetd(getBaseContext(), args);
                    break;
                case "deploy":
                    PrefStore.showNotification(getBaseContext(), null);
                    // a new image (Configure has arguments): its desktop has
                    // the panel, and the app's button over it, at the top left
                    if (args == null || args.trim().isEmpty())
                        com.freerdp.freerdpcore.presentation.FloatingToolbar.forgetPlace(getApplicationContext());
                    if (!EnvUtils.cli(getApplicationContext(), cmd, args))
                        break;
                    // What Install's question chose to start with Android: not
                    // before there is a whole container to start, or Home and
                    // Android's boot would start one that is not.
                    String autostart = intent.getStringExtra("autostart");
                    // "off": Install's dialog said not to start with Android
                    if (autostart != null) {
                        boolean on = !InstallDialog.OFF.equals(autostart);
                        TrixieLauncher.setAutostart(getApplicationContext(), on,
                                on ? autostart : PrefStore.getAutostartMode(getApplicationContext()),
                                PrefStore.getAutostartDelay(getApplicationContext()));
                    }
                    // After successful deployment, start the debian instance
                    EnvUtils.cli(getApplicationContext(), "start",
                            "-m -d " + PrefStore.getStartDesktop(getApplicationContext()));
                    break;
                case "start":
                    if (!starting.compareAndSet(false, true))
                        break;
                    // the tricerasplash has the console's lines from the start
                    // until the desktop's client opens; a start that does not
                    // open it takes them away CONSOLE_KEPT_MS after it
                    // A start of the container starts with an empty console,
                    // as a stop does, wherever it was asked for. Not a start
                    // of one component (power, network), and not the boot's,
                    // which may leave a container Home has started as it is,
                    // with that start's lines.
                    if ((args == null || args.startsWith("-")) && !boot)
                        clearConsole();
                    com.freerdp.freerdpcore.presentation.Tricerasplash.setConsoleShown(true);
                    try {
                        PrefStore.showNotification(getBaseContext(), null);
                        EnvUtils.cli(getApplicationContext(), cmd, args);
                    } finally {
                        com.freerdp.freerdpcore.presentation.Tricerasplash.hideConsoleAfter(CONSOLE_KEPT_MS);
                        starting.set(false);
                    }
                    break;
                case "restart":
                    // The container stops as at STOP and then starts as at
                    // START, one after the other in this thread: a start
                    // asked for separately would not wait for the stop.
                    PrefStore.showNotification(getBaseContext(), null);
                    clearConsole();
                    EnvUtils.cli(getApplicationContext(), "stop", "-u");
                    if (!starting.compareAndSet(false, true))
                        break;
                    com.freerdp.freerdpcore.presentation.Tricerasplash.setConsoleShown(true);
                    try {
                        EnvUtils.cli(getApplicationContext(), "start",
                                "-m -d " + PrefStore.getStartDesktop(getApplicationContext()));
                    } finally {
                        com.freerdp.freerdpcore.presentation.Tricerasplash.hideConsoleAfter(CONSOLE_KEPT_MS);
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
                    clearConsole();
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
                    if ("stop".equals(cmd) && "-u".equals(args))
                        clearConsole();
                    EnvUtils.cli(getApplicationContext(), cmd, args);
            }
          } finally {
            if (changes(cmd)) changing.decrementAndGet();
          }
        });
        thread.start();
    }
}
