package com.desktopecho.trixie;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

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
    // what the shell prints, a line at a time, then EOF when it has ended;
    // each shell has its own
    private static BlockingQueue<String> out;
    private static final String EOF = new String("eof");

    private RootShell() {
    }

    /*
     * The shell commands that look for processes by name, as "$(...)" whose
     * output is the pids, the first pid or the names found. One busybox grep
     * reads them all: Android 6's shell goes on for ever in its own "read"
     * when the process whose name it reads ends at that moment.
     */
    static String pids(String bin, String name) {
        return "$(\"" + bin + "/busybox\" grep -lx " + name + " /proc/[0-9]*/comm 2>/dev/null | "
                + "\"" + bin + "/busybox\" cut -d/ -f3)";
    }

    static String firstPid(String bin, String name) {
        return "$(\"" + bin + "/busybox\" grep -lx " + name + " /proc/[0-9]*/comm 2>/dev/null | "
                + "\"" + bin + "/busybox\" sed -n '1s|^/proc/\\([0-9]*\\)/comm$|\\1|p')";
    }

    public static String names(String bin, String... names) {
        StringBuilder cmd = new StringBuilder("$(\"" + bin + "/busybox\" grep -hx");
        for (String name : names) cmd.append(" -e ").append(name);
        return cmd.append(" /proc/[0-9]*/comm 2>/dev/null)").toString();
    }

    /**
     * Run a script as root.
     *
     * @param script    shell commands; run in a subshell, so they change
     *                  nothing for the next job
     * @param timeoutMs how long it may take before the shell is given up
     * @return its output (stdout and stderr), or null without root
     */
    public static synchronized String run(String script, long timeoutMs) {
        return job("(\n" + script + "\n) </dev/null 2>&1", timeoutMs);
    }

    /**
     * Run a script as root in the shell itself, with no subshell: for jobs
     * that run all the time, as a subshell is a process each time. The
     * script must not exit or cd, and keeps its variables local ("local" in
     * a function), as they stay in the shell for the next jobs.
     *
     * @return its output (stdout and stderr), or null without root
     */
    public static synchronized String runInShell(String script, long timeoutMs) {
        return job("{\n" + script + "\n} </dev/null 2>&1", timeoutMs);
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
        final BufferedReader reader = new BufferedReader(new InputStreamReader(shell.getInputStream()));
        final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
        out = lines;
        // A thread of its own reads: the end of su does not end the wait for
        // a line where the root manager runs the shell (Magisk), as that
        // shell keeps the pipe. A job that does not come back then holds
        // this thread, and not every later job of the app.
        Thread read = new Thread("root-shell") {
            @Override
            public void run() {
                try {
                    String line;
                    while ((line = reader.readLine()) != null) lines.add(line);
                } catch (IOException e) {
                    // the shell ended
                }
                lines.add(EOF);
            }
        };
        read.setDaemon(true);
        read.start();
    }

    private static String send(String script, long timeoutMs) throws IOException {
        long until = android.os.SystemClock.elapsedRealtime() + timeoutMs;
        in.writeBytes(script + "\necho " + END + "\n");
        in.flush();
        StringBuilder result = new StringBuilder();
        while (true) {
            String line;
            try {
                line = out.poll(Math.max(0, until - android.os.SystemClock.elapsedRealtime()),
                        TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
            // too late (null), or the shell ended
            if (line == null || line == EOF) return null;
            if (line.endsWith(END)) {
                result.append(line, 0, line.length() - END.length());
                return result.toString();
            }
            result.append(line).append('\n');
        }
    }

    // Its input closed, a shell that still runs a job ends after it.
    private static void close() {
        Process current = shell;
        DataOutputStream input = in;
        shell = null;
        in = null;
        out = null;
        try {
            if (input != null) input.close();
        } catch (IOException e) {
            // it ended
        }
        if (current != null) current.destroy();
    }
}
