package com.desktopecho.trixie;

import android.content.Context;
import android.os.StatFs;
import android.os.SystemClock;

/**
 * The last five minutes of the device's processor, memory, GPU, network and
 * storage, for the Status screen's graphs: a sample every EVERY_MS, kept
 * here for as long as the app's process lives, so the graphs are full when
 * the screen opens.
 *
 * The GPU's load is what its kernel driver says for the last moment
 * (KGSL's gpu_busy_percentage, a devfreq's load, /proc/mali/utilization),
 * and its clock what its devfreq or Mali driver says; either is left out
 * where the driver does not say it. A Mali whose driver has no such file
 * but traces its jobs (kbase's mali:sysgraph_gpu event: a job given to a
 * slot, a job done) has its load worked out from the trace, the share of
 * the time any slot had a job, while a Status screen is open, the app's or
 * the desktop's: reading the trace takes the processor a tenth of a second
 * or more every sample while the GPU is busy, which a phone should not pay
 * when no one looks. The trace is a tracefs instance of its own,
 * trixie-gpu, which leaves the system's trace alone, and is turned off
 * again when no Status is open.
 *
 * While the container runs, each sample is also written to its
 * /run/trixie/stats (a tmpfs: memory, not storage), all of them, a line
 * each, for the desktop's Status (trixie-status): it opens with the same
 * five minutes. While that is open (it touches trixie-status-wanted in its
 * /run/user folder every few seconds), "trixie-battery --status" goes to
 * /run/trixie/battery with every sample, and "trixie status" to
 * /run/trixie/status once a minute.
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

    /** Every 2 seconds: 150 values in five minutes, a step of a few dp on
     *  the widest graph, so a line rather than a staircase, and a moment's
     *  load is still seen; each sample is the shell's "read" and two "cat"s. */
    public static final long EVERY_MS = 2000;
    /** As many samples as give SIZE - 1 values between them: five minutes. */
    public static final int SIZE = 151;

    public static final class Sample {
        /** SystemClock.elapsedRealtime(), which goes on while the device sleeps. */
        public long at;
        public long cpuTotal, cpuIdle;
        public long memTotalKb, memUsedKb, swapTotalKb, swapUsedKb;
        public long rx, tx;
        public long diskTotal, diskUsed;
        /** The GPU's load in percent, -1 where its driver does not say;
         *  its clock and highest clock in Hz, 0 where not said. */
        public int gpuLoad = -1;
        public long gpuClock, gpuMax;
        /** The GPU's name as its driver gives it ("Adreno 619",
         *  "Mali-G57"), null where it gives none. */
        public String gpuName;
    }

    // The GPU's figures, after "==gpu": "load N", "clock CUR MAX", or a
    // Mali's "mali gpu/gp/pp=N/.." (out of 256) and "maliclock ..."; L is
    // set where the driver said a load
    private static final String GPU = "echo ==gpu; g=/sys/class/kgsl/kgsl-3d0; d=; L=; "
            + "if [ -r $g/gpu_busy_percentage ]; then read b x < $g/gpu_busy_percentage; echo \"load $b\"; L=1; d=$g/devfreq; "
            + "else for x in /sys/class/devfreq/*; do case \"${x##*/}\" in *gpu*|*mali*|*kgsl*) d=$x; break;; esac; done; fi; "
            + "if [ -n \"$d\" ] && [ -r $d/cur_freq ]; then read c < $d/cur_freq; read m < $d/max_freq; echo \"clock $c $m\"; "
            + "[ -r $d/load ] && { read l < $d/load; echo \"load ${l%%@*}\"; L=1; }; fi; "
            + "[ -r /proc/mali/utilization ] && { read u < /proc/mali/utilization; echo \"mali $u\"; L=1; }; "
            // not quoted: where the driver says its clock and its possible
            // clocks on two lines (a Mali-T760's r6p0), echo makes them one
            + "m=/sys/class/misc/mali0/device/clock; [ -r $m ] && echo maliclock $(cat $m); "
            + "[ -r $g/gpu_model ] && echo \"model $(cat $g/gpu_model)\"; "
            + "[ -r /sys/class/misc/mali0/device/gpuinfo ] && echo \"model $(cat /sys/class/misc/mali0/device/gpuinfo)\"; "
            + "ls -d /sys/devices/platform/mali-utgard* >/dev/null 2>&1 && echo \"model Mali-400\"; "
            + "[ -r /proc/gpufreq/gpufreq_var_dump ] && echo \"mtkclock $(head -1 /proc/gpufreq/gpufreq_var_dump) $(cat /proc/gpufreq/gpufreq_opp_dump 2>/dev/null | tr '\\n' ' ')\"; "
            + "true";

    // A Mali's load from kbase's job trace, where its driver said none (L)
    // and its trace has the event: with W=1 (a Status is open) the trace's
    // instance is turned on, and at each sample the time between the last
    // sample's mark and this one's is read from it, the share of it any
    // slot had a job given and not yet done ("msg=2 ... param2=SLOT", "msg=3
    // ... param2=SLOT"), and it is emptied for the next; without, it is
    // turned off. What comes before the first mark is left out; a window
    // whose first mark the trace lost (it ran full) has only its last, and
    // gives nothing.
    private static final String MALI_TRACE = "t=/sys/kernel/tracing; [ -d $t/instances ] || t=/sys/kernel/debug/tracing; "
            + "e=$t/instances/trixie-gpu; if [ -z \"$L\" ] && [ -d $t/events/mali/sysgraph_gpu ]; then "
            + "if [ \"$W\" = 1 ]; then "
            + "[ -d $e ] || { mkdir $e && echo 256 > $e/buffer_size_kb; }; "
            + "read on < $e/events/mali/sysgraph_gpu/enable; "
            + "if [ \"$on\" = 1 ]; then echo trixie-gpu > $e/trace_marker; "
            + "\"$B/busybox\" grep -E 'tracing_mark_write: trixie-gpu$|sysgraph_gpu: msg=[23] ' $e/trace | \"$B/busybox\" awk '"
            + "$NF == \"trixie-gpu\" { t = $(NF - 2) + 0; if (s == \"\") { s = t; l = t } else { if (n > 0) u += t - l; e = t; l = t } next } "
            + "s == \"\" { next } "
            + "{ t = $(NF - 5) + 0; if (n > 0) u += t - l; l = t; j = $NF } "
            + "$(NF - 3) == \"msg=2\" { c[j]++; n++; next } "
            + "c[j] > 0 { c[j]--; n-- } "
            + "END { if (e > s) printf \"load %d\\n\", 100 * u / (e - s) + 0.5 }'; "
            + "else echo 1 > $e/events/mali/sysgraph_gpu/enable; fi; "
            + "echo > $e/trace; echo trixie-gpu > $e/trace_marker; "
            + "elif [ -d $e ]; then read on < $e/events/mali/sysgraph_gpu/enable; "
            + "[ \"$on\" = 1 ] && { echo 0 > $e/events/mali/sysgraph_gpu/enable; echo > $e/trace; }; fi; fi; true";

    /** Whether the desktop's Status is open, as the last publish found. */
    private static volatile boolean desktopWanted;

    private static final Sample[] ring = new Sample[SIZE];
    private static int count = 0;
    private static Thread thread;
    private static volatile Runnable listener;
    private static volatile String disk;
    private static String bin, env;

    private StatsHistory() {
    }

    /** Starts sampling, once in the process. */
    public static synchronized void start(Context context) {
        if (thread != null) return;
        disk = context.getApplicationContext().getFilesDir().getPath();
        bin = PrefStore.getBinDir(context);
        env = PrefStore.getEnvDir(context);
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
                        "read l < /proc/stat; echo \"$l\"; cat /proc/meminfo; echo ==; cat /proc/net/dev; " + GPU
                        + "; W=" + (listener != null || desktopWanted ? 1 : 0) + "; B=" + bin + "; " + MALI_TRACE, 5000);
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
                    publish();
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

    private static String initd = "";
    private static volatile String gpuPath, cpuName, cpuCores, memoryType;

    /** The memory's type ("LPDDR4X"), where the container found it; null
     *  elsewhere. */
    public static String memoryType() {
        return memoryType;
    }

    /** The processor's name ("Snapdragon 480") and its cores ("2× Kryo 4XX
     *  Gold + 6× Kryo 4XX Silver"), as the container's boot found them
     *  (trixie-status --cpu, in its /run/trixie/cpu); null before that. */
    public static String cpuName() {
        return cpuName;
    }

    public static String cpuCores() {
        return cpuCores;
    }

    /**
     * The way the container's programs draw, as its desktop session picks
     * it (etc/xrdp/startwm.sh): "Turnip", "VirGL" or "LLVMpipe" (Mesa
     * drawing on the processor), "Hybris" where the session's programs
     * have the vendor's driver, and "Hybris + VirGL" or "Hybris + LLVMpipe"
     * where only programs that ask for it do (/etc/novirgl); null where
     * the container is not running.
     */
    public static String gpuPath() {
        return gpuPath;
    }
    private static long statusAt = 0;

    /**
     * Every sample so far into the container's /run/trixie/stats, a line
     * each: "AT CPU-TOTAL CPU-IDLE MEM-TOTAL MEM-USED SWAP-TOTAL SWAP-USED RX
     * TX DISK-TOTAL DISK-USED GPU-LOAD GPU-CLOCK GPU-MAX", AT being
     * elapsedRealtime (the container's CLOCK_BOOTTIME). Through the mounts
     * of the container's init, whose /run it is; nothing where it is not
     * running.
     */
    private static void publish() {
        StringBuilder lines = new StringBuilder();
        for (Sample s : snapshot())
            lines.append(s.at).append(' ').append(s.cpuTotal).append(' ').append(s.cpuIdle).append(' ')
                    .append(s.memTotalKb).append(' ').append(s.memUsedKb).append(' ')
                    .append(s.swapTotalKb).append(' ').append(s.swapUsedKb).append(' ')
                    .append(s.rx).append(' ').append(s.tx).append(' ')
                    .append(s.diskTotal).append(' ').append(s.diskUsed).append(' ')
                    .append(s.gpuLoad).append(' ').append(s.gpuClock).append(' ').append(s.gpuMax).append('\n');
        // "trixie status" once a minute while the desktop's Status is open
        long now = SystemClock.elapsedRealtime();
        boolean status = now - statusAt >= 60000;
        String answer = RootShell.run(
                // the container's init: the one found last time, else looked for
                "i=" + initd + "; n=; [ -n \"$i\" ] && read n < /proc/$i/comm 2>/dev/null; "
                + "[ \"$n\" = initd ] || { i=; for d in /proc/[0-9]*; do read n < $d/comm || continue; "
                + "[ \"$n\" = initd ] && { i=${d#/proc/}; break; }; done 2>/dev/null; }; "
                + "[ -n \"$i\" ] || exit 0; echo \"initd $i\"; "
                // the GPU's path: core/gpu's mode, else virgl where its test passed
                + "c=/proc/$i/root; m=; [ -r $c/run/gpu/mode ] && read m < $c/run/gpu/mode; "
                + "[ -e $c/run/virgl/ok ] && [ ! -e $c/etc/novirgl ] && v=virgl || v=; "
                // the session's programs on the vendor's driver
                + "[ ! -e $c/etc/novirgl ] && [ -e $c/usr/lib/hybris/libhybris/eglplatform_x11.so ] && v=\"$v driver\"; "
                + "echo \"gpupath $m $v\"; "
                + "[ -r $c/run/trixie/cpu ] && { { read n; read k; read t; } < $c/run/trixie/cpu; echo \"cpuname $n\"; echo \"cpucores $k\"; echo \"memtype $t\"; }; "
                + "r=$c/run/trixie; [ -d $r ] || exit 0; "
                + "cat > $r/stats.new <<'TRIXIE_STATS'\n" + lines + "TRIXIE_STATS\n"
                + "chmod 644 $r/stats.new; mv -f $r/stats.new $r/stats; "
                // wanted: touched in the last 20 seconds
                + "w=$(stat -c %Y /proc/$i/root/run/user/*/trixie-status-wanted 2>/dev/null | sort -n | tail -1); "
                + "[ -n \"$w\" ] && [ $(( $(date +%s) - w )) -lt 20 ] || exit 0; echo wanted; "
                + "b=" + bin + "; \"$b/busybox\" sh \"$b/trixie-battery\" --status > $r/battery.new 2>/dev/null; "
                + "chmod 644 $r/battery.new; mv -f $r/battery.new $r/battery; "
                + (status ? "(cd \"" + env + "\"; PATH=\"$b:$PATH\" \"$b/trixie\" status) > $r/status.new 2>/dev/null; "
                        + "chmod 644 $r/status.new; mv -f $r/status.new $r/status; echo status; " : ""),
                status ? 60000 : 10000);
        if (answer == null) return;
        String found = "", path = null;
        for (String line : answer.split("\n")) {
            if (line.startsWith("initd ")) found = line.substring(6).trim();
            else if (line.startsWith("cpuname ")) cpuName = line.substring(8).trim().isEmpty() ? null : line.substring(8).trim();
            else if (line.startsWith("cpucores ")) cpuCores = line.substring(9).trim().isEmpty() ? null : line.substring(9).trim();
            else if (line.startsWith("memtype")) memoryType = line.substring(7).trim().isEmpty() ? null : line.substring(7).trim();
            else if (line.startsWith("gpupath")) {
                String words = " " + line.substring(7).trim() + " ";
                String desktop = words.contains(" virgl ") ? "VirGL" : "LLVMpipe";
                path = words.contains(" turnip ") ? "Turnip"
                        : words.contains(" hybris ") ? (words.contains(" driver ") ? "Hybris" : "Hybris + " + desktop)
                        : desktop;
            }
            else if (line.equals("status")) statusAt = now;
        }
        initd = found.matches("[0-9]+") ? found : "";
        gpuPath = path;
        // not wanted: "trixie status" again as soon as it is
        desktopWanted = answer.contains("wanted");
        if (!desktopWanted) statusAt = 0;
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

    private static void gpuLine(Sample s, String line, String[] w) {
        java.util.regex.Matcher m;
        switch (w[0]) {
            case "model":
                if (s.gpuName == null && w.length > 1) s.gpuName = gpuName(w[1]);
                break;
            case "load":
                if (w.length > 1 && s.gpuLoad < 0) s.gpuLoad = (int) Math.min(100, number(w[1].replaceAll("[^0-9]", "")));
                break;
            case "clock":
                if (w.length > 2) {
                    s.gpuClock = number(w[1]);
                    s.gpuMax = number(w[2]);
                }
                break;
            case "mali":
                // a Mali-400's "gpu/gp/pp=G/GP/PP", each out of 256; a
                // MediaTek kernel's "gpu=N [Freq : F]", in percent
                m = java.util.regex.Pattern.compile("=\\s*(\\d+)").matcher(line);
                if (m.find() && s.gpuLoad < 0)
                    s.gpuLoad = line.contains("gpu/gp/pp") ? Math.round(100f * number(m.group(1)) / 256)
                            : (int) Math.min(100, number(m.group(1)));
                break;
            case "maliclock":
                // "current_gpu_clk_freq : 198000 KHz possible_freqs : 198000, 297000 (KHz)"
                m = java.util.regex.Pattern.compile("current_gpu_clk_freq\\s*:\\s*(\\d+)").matcher(line);
                if (m.find() && s.gpuClock == 0) {
                    s.gpuClock = number(m.group(1)) * 1000;
                    int at = line.indexOf("possible_freqs");
                    if (at > 0) for (String f : line.substring(at).split("[^0-9]+"))
                        if (!f.isEmpty()) s.gpuMax = Math.max(s.gpuMax, number(f) * 1000);
                }
                break;
            case "mtkclock":
                // a MediaTek kernel: "GPU current frequency = 299000KHz", then "[0] freq = 520000, ..."
                m = java.util.regex.Pattern.compile("frequency\\s*=\\s*(\\d+)").matcher(line);
                if (m.find() && s.gpuClock == 0) {
                    s.gpuClock = number(m.group(1)) * 1000;
                    java.util.regex.Matcher f = java.util.regex.Pattern.compile("freq\\s*=\\s*(\\d+)").matcher(line);
                    while (f.find()) s.gpuMax = Math.max(s.gpuMax, number(f.group(1)) * 1000);
                }
                break;
        }
    }

    /** "Adreno619v1" (KGSL) is "Adreno 619"; "Mali-T76x" (a Mali's gpuinfo,
     *  its family) is "Mali-T760". */
    static String gpuName(String model) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)adreno\\s*(\\d+)").matcher(model);
        if (m.find()) return "Adreno " + m.group(1);
        if (model.matches("Mali-[A-Z]\\d+x")) return model.substring(0, model.length() - 1) + "0";
        return model;
    }

    private static Sample parse(String answer) {
        Sample s = new Sample();
        long memFree = 0, memAvailable = -1, buffers = 0, cached = 0, swapFree = 0;
        boolean net = false, gpu = false;
        for (String line : answer.split("\n")) {
            line = line.trim();
            if (line.equals("==")) {
                net = true;
                continue;
            }
            if (line.equals("==gpu")) {
                gpu = true;
                continue;
            }
            String[] w = line.split("\\s+");
            if (gpu) {
                gpuLine(s, line, w);
            } else if (net) {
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
