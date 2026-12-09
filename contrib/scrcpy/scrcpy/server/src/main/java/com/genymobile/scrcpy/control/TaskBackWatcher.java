package com.genymobile.scrcpy.control;

import com.genymobile.scrcpy.AndroidVersions;
import com.genymobile.scrcpy.device.Device;
import com.genymobile.scrcpy.util.Ln;
import com.genymobile.scrcpy.wrappers.ServiceManager;

import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.Parcelable;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Trixie.apk: reports when an app moves its own task to the back on a display, as Android does at an app's first screen on Back (from
 * Android 12, for an app started from its launcher icon) and as some apps do themselves (Gmail). On a phone the home screen then shows;
 * a display of its own has no home screen and nothing else, so the task stays in view and Back seems to do nothing. The task stays on the
 * display, so AppEndWatcher, which counts tasks, does not see it go.
 * <p>
 * From Android 12, Android tells task stack listeners (onTaskMovedToBack). Before, it tells no one, but logs "moveTaskToBack: " and the
 * task, which this reads from the log.
 */
final class TaskBackWatcher {

    interface Listener {
        // A task moved to the back: on displayId, or on a display not known (Device.DISPLAY_ID_NONE)
        void onTaskMovedToBack(int taskId, int displayId);
    }

    private static final String LISTENER_INTERFACE = "android.app.ITaskStackListener";
    // "moveTaskToBack: Task{f66cc2d #266 ..." (Android 11), "moveTaskToBack: TaskRecord{f66cc2d #266 ..." (Android 10)
    private static final Pattern LOG_LINE = Pattern.compile("moveTaskToBack: \\w+\\{\\w+ #(\\d+)");

    private final Listener listener;
    private Object registered; // the ITaskStackListener given to Android
    private Process logcat;

    TaskBackWatcher(Listener listener) {
        this.listener = listener;
    }

    synchronized void start() {
        try {
            if (Build.VERSION.SDK_INT >= AndroidVersions.API_31_ANDROID_12) {
                startListener();
            } else {
                startLogReader();
            }
        } catch (Exception e) {
            Ln.w("Could not watch for tasks moved to the back", e);
        }
    }

    synchronized void stop() {
        if (registered != null) {
            try {
                IInterface manager = ServiceManager.getActivityTaskManager().getManager();
                Class<?> cls = Class.forName(LISTENER_INTERFACE);
                manager.getClass().getMethod("unregisterTaskStackListener", cls).invoke(manager, registered);
            } catch (Exception e) {
                // the server ends anyway
            }
            registered = null;
        }
        if (logcat != null) {
            logcat.destroy();
            logcat = null;
        }
    }

    private void startListener() throws Exception {
        // The transaction code of onTaskMovedToBack differs between versions (the order of the interface's methods): take this version's.
        Field codeField = Class.forName(LISTENER_INTERFACE + "$Stub").getDeclaredField("TRANSACTION_onTaskMovedToBack");
        codeField.setAccessible(true);
        final int code = codeField.getInt(null);
        Class<?> taskInfoClass = Class.forName("android.app.ActivityManager$RunningTaskInfo");
        final Parcelable.Creator<?> creator = (Parcelable.Creator<?>) taskInfoClass.getField("CREATOR").get(null);
        final Field taskIdField = taskInfoClass.getField("taskId");
        final Field displayIdField = taskInfoClass.getField("displayId");

        // A binder that answers onTaskMovedToBack and nothing else (the interface is one-way: no replies)
        IBinder binder = new Binder() {
            @Override
            protected boolean onTransact(int c, Parcel data, Parcel reply, int flags) {
                if (c != code) {
                    return c >= FIRST_CALL_TRANSACTION && c <= LAST_CALL_TRANSACTION;
                }
                try {
                    data.enforceInterface(LISTENER_INTERFACE);
                    if (data.readInt() != 0) {
                        Object info = creator.createFromParcel(data);
                        listener.onTaskMovedToBack(taskIdField.getInt(info), displayIdField.getInt(info));
                    }
                } catch (Exception e) {
                    Ln.w("Could not read a task moved to the back", e);
                }
                return true;
            }
        };
        Class<?> cls = Class.forName(LISTENER_INTERFACE);
        Method asInterface = Class.forName(LISTENER_INTERFACE + "$Stub").getMethod("asInterface", IBinder.class);
        Object proxy = asInterface.invoke(null, binder);
        IInterface manager = ServiceManager.getActivityTaskManager().getManager();
        manager.getClass().getMethod("registerTaskStackListener", cls).invoke(manager, proxy);
        registered = proxy;
    }

    private void startLogReader() throws Exception {
        // From now on (-T: the last line before, then what comes), ActivityTaskManager's lines alone
        logcat = new ProcessBuilder("logcat", "-v", "raw", "-T", "1", "ActivityTaskManager:I", "*:S").redirectErrorStream(true).start();
        final Process process = logcat;
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Matcher matcher = LOG_LINE.matcher(line);
                    if (matcher.find()) {
                        listener.onTaskMovedToBack(Integer.parseInt(matcher.group(1)), Device.DISPLAY_ID_NONE);
                    }
                }
            } catch (Exception e) {
                // stopped
            }
        }, "task-back-log");
        thread.setDaemon(true);
        thread.start();
    }
}
