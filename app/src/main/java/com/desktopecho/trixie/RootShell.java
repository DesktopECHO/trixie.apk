package com.desktopecho.trixie;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * The app's one root shell. Root managers show a message each time su is
 * started, so it is started once and kept while the app runs, and all that
 * the app does as root goes through it: the short jobs (the look at the
 * container, the install check, the storage grant), which it runs one at
 * a time and waits for; the container's commands (start, stop, install),
 * which it starts and leaves running (EnvUtils.exec reads what they say
 * from a pipe of their own); and the desktop's guard of Android's bars.
 */
public final class RootShell {

    private static final String END = "__trixie_root_end__";
    // Opening the shell can wait for the root manager to ask the user.
    private static final long OPEN_MS = 30000;

    // After su is refused (or its prompt is not answered), it is not asked
    // again for a while: each su that is refused shows a message too.
    private static final long REFUSED_MS = 3000;
    private static volatile long refusedAt = 0;

    private static volatile Process shell;
    private static DataOutputStream in;
    private static BufferedReader out;

    private RootShell() {
    }

    /**
     * Run a script as root.
     *
     * @param script    shell commands; run in a subshell, so they change
     *                  nothing for the next job
     * @param timeoutMs how long it may take before the shell is ended
     * @return its output (stdout and stderr), or null without root
     */
    public static synchronized String run(String script, long timeoutMs) {
        return job("(\n" + script + "\n) </dev/null 2>&1", timeoutMs);
    }

    /**
     * Run lines in the shell itself, not in a subshell: what they set stays
     * for the next lines given so, and what they start with "&" goes on.
     *
     * @return their output, or null without root
     */
    public static synchronized String runHere(String lines, long timeoutMs) {
        return job(lines, timeoutMs);
    }

    private static String job(String script, long timeoutMs) {
        if (refusedAt != 0 && android.os.SystemClock.elapsedRealtime() - refusedAt < REFUSED_MS)
            return null;
        // A shell that ended since the last job is opened again, once.
        for (int attempt = 0; attempt < 2; attempt++) {
            boolean opened = false;
            try {
                if (shell == null) {
                    open();
                    opened = true;
                }
                String result = send(script, opened ? Math.max(timeoutMs, OPEN_MS) : timeoutMs);
                if (result != null) return result;
            } catch (IOException e) {
                // no root, or the shell ended
            }
            close();
            if (opened) {
                refusedAt = android.os.SystemClock.elapsedRealtime();
                return null;
            }
        }
        return null;
    }

    /**
     * Ask for root again at the next job, as when the user comes back to
     * the app (and may have allowed it in the root manager meanwhile).
     */
    public static void retry() {
        refusedAt = 0;
    }

    private static void open() throws IOException {
        shell = Runtime.getRuntime().exec("su");
        in = new DataOutputStream(shell.getOutputStream());
        out = new BufferedReader(new InputStreamReader(shell.getInputStream()));
    }

    private static String send(String script, long timeoutMs) throws IOException {
        final Process current = shell;
        Thread guard = new Thread() {
            @Override
            public void run() {
                try {
                    Thread.sleep(timeoutMs);
                    current.destroy();
                } catch (InterruptedException e) {
                    // answered
                }
            }
        };
        guard.setDaemon(true);
        guard.start();
        try {
            in.writeBytes(script + "\necho " + END + "\n");
            in.flush();
            StringBuilder result = new StringBuilder();
            String line;
            while ((line = out.readLine()) != null) {
                if (line.endsWith(END)) {
                    result.append(line, 0, line.length() - END.length());
                    return result.toString();
                }
                result.append(line).append('\n');
            }
            return null;
        } finally {
            guard.interrupt();
        }
    }

    private static void close() {
        Process current = shell;
        shell = null;
        in = null;
        out = null;
        if (current != null) current.destroy();
    }
}
