package com.genymobile.scrcpy.control;

import com.genymobile.scrcpy.device.Device;
import com.genymobile.scrcpy.util.Ln;
import com.genymobile.scrcpy.wrappers.ServiceManager;

import android.os.SystemClock;

/**
 * Reports when the app on a new virtual display is gone: after the display has held an activity, it stays without one for EMPTY_GRACE_MS.
 * That covers the app finishing, being killed (Android removes the task of a foreground activity it cannot restore), and being moved to
 * another display. A task Android keeps while restarting the app stays on the display and does not count.
 * <p>
 * The display is reported empty (away) as soon as two polls in a row find it so, long before the app is known to be gone, so that the
 * client hides its window rather than show an empty display; if an activity comes meanwhile, it is reported back.
 * <p>
 * Trixie.apk: the app is also gone when it moves its task to the back (TaskBackWatcher), as at its first screen on Back: on a phone the
 * home screen would show, so the window closes.
 */
final class AppEndWatcher {

    private static final long POLL_INTERVAL_MS = 100;
    // Covers apps that finish one activity just before starting the next
    private static final long EMPTY_GRACE_MS = 1000;

    interface Listener {
        // The display has no activity for now (true), or has one again (false)
        void onAppAway(boolean away);

        void onAppEnded();
    }

    private final Listener listener;
    private volatile int displayId = Device.DISPLAY_ID_NONE;
    private Thread thread;
    private final TaskBackWatcher taskBackWatcher;
    private volatile boolean movedToBack;

    AppEndWatcher(Listener listener) {
        this.listener = listener;
        taskBackWatcher = new TaskBackWatcher(this::onTaskMovedToBack);
    }

    private void onTaskMovedToBack(int taskId, int taskDisplayId) {
        int id = displayId;
        boolean ours = taskDisplayId == id;
        if (taskDisplayId == Device.DISPLAY_ID_NONE && id != Device.DISPLAY_ID_NONE) {
            try {
                ours = ServiceManager.getActivityTaskManager().hasTask(id, taskId);
            } catch (Exception | AssertionError e) {
                Ln.w("Could not find the display of task " + taskId, e);
            }
        }
        if (ours) {
            Ln.i("The app moved its task to the back on display " + id);
            movedToBack = true;
        }
    }

    // Also called when the display is recreated, to follow the new id
    synchronized void watch(int displayId) {
        this.displayId = displayId;
        if (thread == null) {
            thread = new Thread(this::run, "app-end-watcher");
            thread.setDaemon(true);
            thread.start();
            taskBackWatcher.start();
        }
    }

    synchronized void stop() {
        if (thread != null) {
            thread.interrupt();
        }
        taskBackWatcher.stop();
    }

    private void run() {
        boolean seenActivity = false;
        boolean away = false;
        long emptySince = 0;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(POLL_INTERVAL_MS);
                int id = displayId;
                if (movedToBack) {
                    listener.onAppEnded();
                    return;
                }
                int count;
                try {
                    count = ServiceManager.getActivityTaskManager().getActivityTaskCount(id);
                } catch (Exception | AssertionError e) {
                    Ln.w("Could not list the tasks of display " + id + "; app end detection disabled", e);
                    return;
                }

                if (count > 0) {
                    seenActivity = true;
                    emptySince = 0;
                    if (away) {
                        away = false;
                        listener.onAppAway(false);
                    }
                } else if (seenActivity) {
                    long now = SystemClock.uptimeMillis();
                    if (emptySince == 0) {
                        emptySince = now;
                    } else if (now - emptySince >= EMPTY_GRACE_MS) {
                        Ln.i("No app left on display " + id);
                        listener.onAppEnded();
                        return;
                    } else if (!away) {
                        away = true;
                        listener.onAppAway(true);
                    }
                }
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }
}
