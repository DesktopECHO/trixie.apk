package com.desktopecho.trixie;

import android.content.Context;
import android.os.StatFs;
import android.os.SystemClock;

/**
 * The last five minutes of the device's processor, memory, network and
 * storage, for the Status screen's graphs: a sample every EVERY_MS, kept
 * here for as long as the app's process lives, so the graphs are full when
 * the screen opens.
 *
 * A sample is what the kernel counts (/proc/stat's first line,
 * /proc/meminfo, /proc/net/dev), not a percentage: the screen works out the
 * use between two samples, whatever the time between them. They are read by
 * the app's one root shell, which is open anyway (Android 8 and later keep
 * /proc/stat from an app, Android 10 /proc/net/dev), with the shell's own
 * "read" and one "cat": no process of its own, nothing written to storage.
 * The thread only sleeps between samples and holds no wake lock, so a
 * sleeping device takes none, and the graphs have a gap for that time.
 */
public final class StatsHistory {

    public static final long EVERY_MS = 5000;
    /** As many samples as give SIZE - 1 values between them. */
    public static final int SIZE = 61;

    public static final class Sample {
        /** SystemClock.elapsedRealtime(), which goes on while the device sleeps. */
        public long at;
        public long cpuTotal, cpuIdle;
        public long memTotalKb, memUsedKb, swapTotalKb, swapUsedKb;
        public long rx, tx;
        public long diskTotal, diskUsed;
    }

    private static final Sample[] ring = new Sample[SIZE];
    private static int count = 0;
    private static Thread thread;
    private static volatile Runnable listener;
    private static volatile String disk;

    private StatsHistory() {
    }

    /** Starts sampling, once in the process. */
    public static synchronized void start(Context context) {
        if (thread != null) return;
        disk = context.getApplicationContext().getFilesDir().getPath();
        thread = new Thread(StatsHistory::loop, "trixie-stats");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    /** Called, on the sampling thread, after each new sample; null for none. */
    public static void setListener(Runnable r) {
        listener = r;
    }

    /** The samples so far, oldest first. */
    public static synchronized Sample[] snapshot() {
        Sample[] copy = new Sample[count];
        System.arraycopy(ring, 0, copy, 0, count);
        return copy;
    }

    private static void loop() {
        while (true) {
            long began = SystemClock.elapsedRealtime();
            try {
                String answer = RootShell.run(
                        "read l < /proc/stat; echo \"$l\"; cat /proc/meminfo; echo ==; cat /proc/net/dev", 5000);
                if (answer != null) {
                    Sample s = parse(answer);
                    s.at = began;
                    try {
                        StatFs fs = new StatFs(disk);
                        s.diskTotal = fs.getTotalBytes();
                        s.diskUsed = s.diskTotal - fs.getAvailableBytes();
                    } catch (IllegalArgumentException e) {
                        // no such path: no storage figures
                    }
                    add(s);
                    Runnable r = listener;
                    if (r != null) r.run();
                }
            } catch (RuntimeException e) {
                // a sample less
            }
            try {
                Thread.sleep(Math.max(1000, EVERY_MS - (SystemClock.elapsedRealtime() - began)));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static synchronized void add(Sample s) {
        if (count == SIZE) {
            System.arraycopy(ring, 1, ring, 0, SIZE - 1);
            count--;
        }
        ring[count++] = s;
    }

    private static long number(String word) {
        try {
            return Long.parseLong(word);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Sample parse(String answer) {
        Sample s = new Sample();
        long memFree = 0, memAvailable = -1, buffers = 0, cached = 0, swapFree = 0;
        boolean net = false;
        for (String line : answer.split("\n")) {
            line = line.trim();
            if (line.equals("==")) {
                net = true;
                continue;
            }
            String[] w = line.split("\\s+");
            if (net) {
                // "wlan0: rx-bytes 7 more, tx-bytes ..."; some kernels print
                // "wlan0:123" with no space
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String name = line.substring(0, colon).trim();
                String[] n = line.substring(colon + 1).trim().split("\\s+");
                if (name.equals("lo") || n.length < 9) continue;
                s.rx += number(n[0]);
                s.tx += number(n[8]);
            } else if (w[0].equals("cpu") && w.length >= 5) {
                for (int i = 1; i < w.length && i <= 8; i++) s.cpuTotal += number(w[i]);
                s.cpuIdle = number(w[4]) + (w.length > 5 ? number(w[5]) : 0);
            } else if (w.length >= 2) {
                long kb = number(w[1]);
                switch (w[0]) {
                    case "MemTotal:": s.memTotalKb = kb; break;
                    case "MemFree:": memFree = kb; break;
                    case "MemAvailable:": memAvailable = kb; break;
                    case "Buffers:": buffers = kb; break;
                    case "Cached:": cached = kb; break;
                    case "SwapTotal:": s.swapTotalKb = kb; break;
                    case "SwapFree:": swapFree = kb; break;
                }
            }
        }
        // a kernel before 3.14 does not say what is available
        if (memAvailable < 0) memAvailable = memFree + buffers + cached;
        s.memUsedKb = s.memTotalKb - memAvailable;
        s.swapUsedKb = s.swapTotalKb - swapFree;
        return s;
    }
}
