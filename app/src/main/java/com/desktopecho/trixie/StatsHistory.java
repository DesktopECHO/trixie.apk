package com.desktopecho.trixie;

import android.content.Context;
import android.os.StatFs;
import android.os.SystemClock;

/**
 * The last five minutes of the device's processor, memory, network and
 * storage, for the Status screen's graphs and those of the desktop's
 * programs: a sample every EVERY_MS, kept here for as long as the app's
 * process lives, so the graphs are full when they open.
 *
 * While the container runs, each sample is also written to its
 * /run/trixie/stats (a tmpfs: memory, not storage), all of them, a line
 * each, for the desktop's Status (trixie-status): it opens with the same
 * five minutes. While that is open (it touches trixie-status-wanted in its
 * /run/user folder every few seconds), "trixie-battery --status", the voltage
 * and the source of the power go to /run/trixie/battery and "trixie status" to
 * /run/trixie/status, at once and then once a minute. The device's screen
 * goes to /run/trixie/screen, which Android alone knows.
 *
 * A sample is what the kernel counts (/proc/stat's first line,
 * /proc/meminfo, /proc/net/dev), not a percentage: the screen works out the
 * use between two samples, whatever the time between them. They are read by
 * the app's one root shell, which is open anyway (Android 8 and later keep
 * /proc/stat from an app, Android 10 /proc/net/dev), with the shell's own
 * "read" and one "cat": no process of its own, nothing written to storage.
 * The thread only sleeps between samples and holds no wake lock, so a
 * sleeping device takes none, and the graphs have a gap for that time.
 *
 * The battery changes slowly: its level, whether it charges and the power the
 * device uses are sampled once a minute, for twelve hours, for the Status screen and the desktop's
 * Resources. They are in memory too, here and in the container's
 * /run/trixie/battery-history, from which the app's next process takes them
 * over when Android ends this.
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
    }

    /** A command for the kernel's voltage, "Voltage: N": for the desktop, and
     *  for a device whose Android gives none. */
    public static final String VOLTAGE = "for f in /sys/class/power_supply/battery/voltage_now"
            + " /sys/class/power_supply/battery/batt_vol; do"
            + " [ -r $f ] && { echo \"Voltage: $(cat $f)\"; break; }; done";

    /** Once a minute, for twelve hours: 16 KB as text. */
    private static final long BATTERY_EVERY_MS = 60000;
    private static final int BATTERY_SIZE = 721;

    public static final class BatterySample {
        /** SystemClock.elapsedRealtime() when it was taken. */
        public long at;
        public int level;
        public boolean charging;
        /** What the device uses, or with a charger in whose kernel does not
         *  measure what comes in, the power into or out of the battery; -1
         *  where neither is measured. */
        public long microwatts = -1;

        @Override
        public String toString() {
            return at + " " + level + " " + (charging ? 1 : 0) + " " + microwatts;
        }
    }

    // oldest first
    private static final java.util.ArrayDeque<BatterySample> battery = new java.util.ArrayDeque<>();
    private static long batteryAt = 0;
    private static boolean batteryRead = false, batteryNew = false;
    private static final String OUT = "/battery/out";
    private static String outSeen = "";

    // "battery LEVEL STATUS CURRENT VOLTAGE UNIT OUT", if the device has a battery: not a made-up one
    // ("test" in its name, or full at 0 V, as TV boxes have), one that is not
    // in, or a mouse's. Resources (contrib/resources) lists the same ones.
    // The status is "paused" while battery protection has charging off
    // (trixie-battery's "off" file), where some kernels still say "Charging";
    // UNIT is current_now's, "uA" or "mA", as trixie-battery found it out, or
    // "gauge" for MediaTek's (see trixie-battery's gauge()), OUT is "plus" or
    // "minus", current_now's sign for a current out of the battery (see
    // learnOut()), and what is not known is "-". Then "input CURRENT VOLTAGE" for each charger
    // or computer in whose kernel measures it. All of it is the shell's own.
    private static String batteryCommand() {
        return "for b in /sys/class/power_supply/*; do "
                + "case \"${b##*/}\" in *[Tt][Ee][Ss][Tt]*) continue;; esac; "
                + "[ -r $b/type ] && [ -r $b/capacity ] || continue; "
                + "t=; read t < $b/type; [ \"$t\" = Battery ] || continue; "
                + "t=; [ -r $b/scope ] && read t < $b/scope; [ \"$t\" = Device ] && continue; "
                + "p=1; [ -r $b/present ] && read p < $b/present; [ \"$p\" = 0 ] && continue; "
                + "v=1; [ -r $b/voltage_now ] && read v < $b/voltage_now; "
                + "l=; read l < $b/capacity; [ \"$l\" = 100 ] && [ \"$v\" = 0 ] && continue; "
                + "s=; [ -r $b/status ] && read s < $b/status; case \"$s\" in *' '*|'') s=-;; esac; [ -f \"" + disk + "/battery/off\" ] && s=paused; "
                + "c=; [ -r $b/current_now ] && read c < $b/current_now; "
                + "[ -r $b/voltage_now ] || { v=; [ -r $b/batt_vol ] && read v < $b/batt_vol; }; "
                + "u=; [ -r \"" + disk + "/battery/unit\" ] && read u < \"" + disk + "/battery/unit\"; "
                + "[ -r $b/current_now ] || for f in battery mt-battery; do f=/sys/devices/platform/$f/FG_Battery_CurrentConsumption; "
                + "[ -r $f ] && { read c < $f; u=gauge; break; }; done; "
                + "g=; [ -r \"" + disk + OUT + "\" ] && read g < \"" + disk + OUT + "\"; "
                + "echo \"battery $l $s ${c:--} ${v:--} ${u:--} ${g:--}\"; "
                + "for b in /sys/class/power_supply/*; do "
                + "t=; [ -r $b/type ] && read t < $b/type; [ \"$t\" = Battery ] && continue; "
                + "o=; [ -r $b/online ] && read o < $b/online; case \"$o\" in ''|0|-*) continue;; esac; "
                + "c=; for f in input_current_now current_now; do [ -z \"$c\" ] && [ -r $b/$f ] && read c < $b/$f; done; "
                + "v=; [ -r $b/voltage_now ] && read v < $b/voltage_now; "
                + "[ -n \"$c\" ] && [ -n \"$v\" ] && echo \"input $c $v\"; done; break; done 2>/dev/null; true";
    }

    /** A sample of the battery, if a minute has passed since the last. */
    private static void sampleBattery(long now) {
        if (batteryAt > 0 && now - batteryAt < BATTERY_EVERY_MS) return;
        batteryAt = now;
        String answer = RootShell.run(batteryCommand(), 5000);
        if (answer == null) return;
        String[] lines = answer.trim().split("\n"), w = lines[0].trim().split("\\s+");
        if (w.length < 2 || !w[0].equals("battery") || !w[1].matches("[0-9]+")) return;
        BatterySample s = new BatterySample();
        s.at = now;
        s.level = (int) Math.min(100, number(w[1]));
        // not where the battery goes down, as the charger gives less than the
        // device uses: the kernel says "Charging" all the same
        s.charging = w.length > 2 && w[2].equals("Charging")
                && !(w.length > 5 && w[5].equals("gauge") && gauge(w[3]) <= -5);
        s.microwatts = microwatts(lines, w, flowsIn(w, s.charging));
        learnOut(w);
        synchronized (StatsHistory.class) {
            battery.add(s);
            trimBattery(now);
        }
        batteryNew = true;
    }

    /** MediaTek's gauge, in 0.1 mA out of the battery, as mA into it. */
    private static long gauge(String value) {
        return -(int) number(value) / 10;
    }

    /** Keeps which sign of current_now is a current out of the battery, as
     *  drivers differ: the one it has in two samples in a row of 100 mA or more
     *  on battery power. One is not enough, as just after the charger was taken
     *  out the current may still be the one before. */
    private static void learnOut(String[] w) {
        String sign = "";
        if (w.length > 6 && w[2].equals("Discharging") && w[3].matches("-?[0-9]+")
                && (w[5].equals("uA") || w[5].equals("mA"))
                && Math.abs(number(w[3])) >= (w[5].equals("uA") ? 100000 : 100))
            sign = w[3].startsWith("-") ? "minus" : "plus";
        if (!sign.isEmpty() && sign.equals(outSeen) && !sign.equals(w[6]))
            RootShell.run("echo " + sign + " > \"" + disk + OUT + "\" 2>/dev/null; true", 5000);
        outSeen = sign;
    }

    /** Whether the battery takes current: what its sign says once it is known
     *  what that means, and until then that it is CHARGING. A charger that gives
     *  about what the device uses has the current go to and fro, and the kernel
     *  says "Charging" all the while. */
    private static boolean flowsIn(String[] w, boolean charging) {
        if (w.length < 7 || !(w[6].equals("plus") || w[6].equals("minus"))
                || !(w[5].equals("uA") || w[5].equals("mA"))
                || !w[3].matches("-?[0-9]+") || number(w[3]) == 0) return charging;
        return w[3].startsWith("-") != w[6].equals("minus");
    }

    /** What the device uses, worked out as Resources does (device_power in
     *  contrib/resources): what comes in less what the battery takes of it, or
     *  with what the battery adds to it. */
    private static long microwatts(String[] lines, String[] w, boolean flowsIn) {
        double battery = -1, input = input(lines);
        if (w.length > 5 && w[3].matches("-?[0-9]+") && w[4].matches("[0-9]+")) {
            // in \u00b5A, or mA on some phones; 16 A is more than any device takes
            double current = Math.abs(number(w[3])), volts = number(w[4]);
            volts /= volts > 100000 ? 1e6 : 1e3;
            if (w[5].equals("gauge")) current = Math.abs(gauge(w[3]));
            boolean charging = w[2].equals("Charging"), flows = charging || w[2].equals("Discharging");
            // a driver that says 0 then does not measure it
            if (volts > 0 && !(flows && current == 0)) {
                if (w[5].equals("uA") || (current >= 16000 && !w[5].equals("gauge"))) battery = current * volts;
                else if (w[5].equals("mA") || w[5].equals("gauge")) battery = current * 1000 * volts;
                // not known yet: in mA if that is no more than comes in, as
                // trixie-battery's charges_with()
                else if (charging && number(w[1]) < 90 && current >= 100
                        && (input < 0 || current * 1000 * volts <= input)) battery = current * 1000 * volts;
            }
        }
        double watts = input < 0 ? battery : battery < 0 ? input
                : flowsIn ? input - battery : input + battery;
        // less is no measurement of a running device
        return watts >= 50000 ? Math.round(watts) : -1;
    }

    /** What comes in from a charger or a computer, in microwatts; -1 where the
     *  kernel does not measure it. */
    private static double input(String[] lines) {
        for (String line : lines) {
            String[] i = line.trim().split("\\s+");
            if (i.length == 3 && i[0].equals("input") && i[1].matches("-?[0-9]+")
                    && i[2].matches("[0-9]+") && number(i[2]) > 0)
                return Math.abs(number(i[1])) * (number(i[2]) / 1e6);
        }
        return -1;
    }

    /** The battery's samples so far, oldest first: none without a battery. */
    public static synchronized BatterySample[] batterySnapshot() {
        return battery.toArray(new BatterySample[0]);
    }

    private static void trimBattery(long now) {
        while (battery.size() > BATTERY_SIZE
                || (!battery.isEmpty() && now - battery.peek().at > BATTERY_SIZE * BATTERY_EVERY_MS))
            battery.remove();
    }

    /** The samples the app's last process left in the container, before this
     *  one's. */
    private static synchronized void readBattery(java.util.List<String> lines, long now) {
        long before = battery.isEmpty() ? now : battery.peek().at;
        for (int i = lines.size() - 1; i >= 0; i--) {
            String[] w = lines.get(i).split(" ");
            if (w.length < 3) continue;
            BatterySample s = new BatterySample();
            s.at = number(w[0]);
            s.level = (int) number(w[1]);
            s.charging = w[2].equals("1");
            if (w.length > 3 && w[3].matches("[0-9]+")) s.microwatts = number(w[3]);
            if (s.at <= 0 || s.at >= before) continue;
            battery.addFirst(s);
            before = s.at;
        }
        trimBattery(now);
        batteryNew = true;
    }

    private static final Sample[] ring = new Sample[SIZE];
    private static int count = 0;
    private static Thread thread;
    private static volatile Runnable listener;
    private static volatile String disk;
    private static String bin, env;

    private StatsHistory() {
    }

    private static Context app;

    /** The device's screen, held upright as it is made, at the fastest it
     *  draws at that size: width, height and Hz, 0 where that is not known;
     *  null before the app has started. */
    public static int[] screen() {
        if (app == null) return null;
        android.view.Display display = ((android.hardware.display.DisplayManager)
                app.getSystemService(Context.DISPLAY_SERVICE)).getDisplay(android.view.Display.DEFAULT_DISPLAY);
        if (display == null) return null;
        int width, height;
        float hz = display.getRefreshRate();
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            android.view.Display.Mode now = display.getMode();
            width = now.getPhysicalWidth();
            height = now.getPhysicalHeight();
            for (android.view.Display.Mode mode : display.getSupportedModes())
                if (mode.getPhysicalWidth() == width && mode.getPhysicalHeight() == height)
                    hz = Math.max(hz, mode.getRefreshRate());
        } else {
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            display.getRealMetrics(metrics);
            boolean turned = display.getRotation() % 2 == 1;
            width = turned ? metrics.heightPixels : metrics.widthPixels;
            height = turned ? metrics.widthPixels : metrics.heightPixels;
        }
        return width > 0 && height > 0 ? new int[]{width, height, Math.round(hz)} : null;
    }

    /** Where the device's power comes from, as Android and the Status screen
     *  have it, for the desktop's: the kernel can call a charger USB. */
    private static String powerSource() {
        android.content.Intent now = app.registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        switch (now == null ? 0 : now.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)) {
            case 0: return "Battery";
            case android.os.BatteryManager.BATTERY_PLUGGED_USB: return "USB";
            case android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS: return "Wireless";
            default: return "AC";
        }
    }

    /** Starts sampling, once in the process. */
    public static synchronized void start(Context context) {
        app = context.getApplicationContext();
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
                    sampleBattery(began);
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
    private static volatile String gpuPath, gpuName, gpuModule, displayModule, cpuName, cpuCores, memoryType;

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
     * it (etc/xrdp/startwm.sh), by the names of the GPU setting: "Turnip",
     * "Hybris", "VirGL" or "Software"; null where the
     * container is not running.
     */
    public static String gpuPath() {
        return gpuPath;
    }

    /** The GPU's name as its driver gives it ("Adreno 619", "Mali-G57");
     *  null where none does, or the container is not running. */
    public static String gpuName() {
        return gpuName;
    }

    /** The kernel's module for the GPU ("mali_kbase", "mali"), or its driver
     *  by the kernel's name where it is built in ("kgsl-3d"); null as above. */
    public static String gpuModule() {
        return gpuModule;
    }

    /** The same for the display, which shows what the GPU drew ("msm_drm",
     *  "mtkfb"). */
    public static String displayModule() {
        return displayModule;
    }

    private static long statusAt = 0;

    /**
     * Every sample so far into the container's /run/trixie/stats, a line
     * each: "AT CPU-TOTAL CPU-IDLE MEM-TOTAL MEM-USED SWAP-TOTAL SWAP-USED RX
     * TX DISK-TOTAL DISK-USED", AT being
     * elapsedRealtime (the container's CLOCK_BOOTTIME). Through the mounts
     * of the container's init, whose /run it is; nothing where it is not
     * running. The battery's, after a new one, go to battery-history, a line
     * each: "AT LEVEL CHARGING MICROWATTS", charging
     * as 1 or 0.
     */
    private static void publish() {
        StringBuilder lines = new StringBuilder();
        for (Sample s : snapshot())
            lines.append(s.at).append(' ').append(s.cpuTotal).append(' ').append(s.cpuIdle).append(' ')
                    .append(s.memTotalKb).append(' ').append(s.memUsedKb).append(' ')
                    .append(s.swapTotalKb).append(' ').append(s.swapUsedKb).append(' ')
                    .append(s.rx).append(' ').append(s.tx).append(' ')
                    .append(s.diskTotal).append(' ').append(s.diskUsed).append('\n');
        // what the app's last process left is read before any is written
        StringBuilder batteryLines = new StringBuilder();
        if (!batteryRead) {
            batteryLines.append("echo batteryread; [ -r $r/battery-history ] && sed 's/^/batterywas /' $r/battery-history; ");
        } else if (batteryNew) {
            batteryLines.append("cat > $r/battery-history.new <<'TRIXIE_STATS'\n");
            for (BatterySample s : battery) batteryLines.append(s).append('\n');
            batteryLines.append("TRIXIE_STATS\nchmod 644 $r/battery-history.new; mv -f $r/battery-history.new $r/battery-history; echo batterywritten; ");
        }
        // "trixie status" once a minute while the desktop's Status is open
        long now = SystemClock.elapsedRealtime();
        boolean status = now - statusAt >= 60000;
        int[] size = screen();
        String screen = size == null ? "" : size[0] + " " + size[1] + " " + size[2];
        String answer = RootShell.run(
                // the container's init: the one found last time, else looked for
                "i=" + initd + "; n=; [ -n \"$i\" ] && n=$(cat /proc/$i/comm 2>/dev/null); "
                + "[ \"$n\" = initd ] || i=" + RootShell.firstPid(bin, "initd") + "; "
                + "[ -n \"$i\" ] || exit 0; echo \"initd $i\"; "
                // the GPU's path: core/gpu's mode, else virgl where its test passed
                + "c=/proc/$i/root; m=; [ -r $c/run/gpu/mode ] && read m < $c/run/gpu/mode; "
                + "[ -e $c/run/virgl/ok ] && [ ! -e $c/etc/novirgl ] && v=virgl || v=; "
                // the session's programs on the vendor's driver
                + "[ ! -e $c/etc/novirgl ] && [ -e $c/usr/lib/hybris/libhybris/eglplatform_x11.so ] && v=\"$v driver\"; "
                + "echo \"gpupath $m $v\"; "
                // its name: the kernel driver's, else what Android's own
                // driver said in core/gpu's test
                + "g=/sys/class/kgsl/kgsl-3d0/gpu_model; [ -r $g ] || g=/sys/class/misc/mali0/device/gpuinfo; "
                + "if [ -r $g ]; then read n k < $g; echo \"gpuname $n\"; "
                + "else echo \"gpuname $(sed -n 's/^OpenGL ES profile renderer: //p' $c/run/gpu/test.log 2>/dev/null | head -n 1)\"; fi; "
                // its kernel module: the driver's, or the driver itself where
                // it is built in, by the module's name where /sys/module has it
                + "mod() { for d in \"$@\"; do d=/sys/class/$d/device/driver; [ -e $d ] || continue; "
                + "(cd -P $d/module 2>/dev/null || cd -P $d && echo ${PWD##*/}); break; done; }; "
                + "m=$(mod kgsl/kgsl-3d0 misc/mali0 misc/mali); "
                + "[ \"$m\" = mali ] && [ -e /sys/module/mali_kbase ] && m=mali_kbase; "
                + "[ \"$m\" = mali-utgard ] && [ -e /sys/module/mali ] && m=mali; echo \"gpumodule $m\"; "
                + "echo \"displaymodule $(mod drm/card0 graphics/fb0)\"; "
                + "[ -r $c/run/trixie/cpu ] && { { read n; read k; read t; } < $c/run/trixie/cpu; echo \"cpuname $n\"; echo \"cpucores $k\"; echo \"memtype $t\"; }; "
                + "r=$c/run/trixie; [ -d $r ] || exit 0; "
                + "cat > $r/stats.new <<'TRIXIE_STATS'\n" + lines + "TRIXIE_STATS\n"
                + "chmod 644 $r/stats.new; mv -f $r/stats.new $r/stats; "
                + (screen.isEmpty() ? "" : "s=; [ -r $r/screen ] && read s < $r/screen; [ \"$s\" = \"" + screen
                        + "\" ] || { echo \"" + screen + "\" > $r/screen.new; chmod 644 $r/screen.new; mv -f $r/screen.new $r/screen; }; ")
                + batteryLines
                // wanted: touched in the last 20 seconds
                + "w=$(stat -c %Y /proc/$i/root/run/user/*/trixie-status-wanted 2>/dev/null | sort -n | tail -1); "
                + "[ -n \"$w\" ] && [ $(( $(date +%s) - w )) -lt 20 ] || exit 0; echo wanted; "
                + (status ? "b=" + bin + "; { \"$b/busybox\" sh \"$b/trixie-battery\" --status; " + VOLTAGE + "; echo \"Source: " + powerSource() + "\"; "
                        + "[ -r \"" + disk + OUT + "\" ] && echo \"Out: $(cat \"" + disk + OUT + "\")\"; } > $r/battery.new 2>/dev/null; "
                        + "chmod 644 $r/battery.new; mv -f $r/battery.new $r/battery; "
                        + "(cd \"" + env + "\"; PATH=\"$b:$PATH\" \"$b/trixie\" status) > $r/status.new 2>/dev/null; "
                        + "chmod 644 $r/status.new; mv -f $r/status.new $r/status; echo status; " : ""),
                status ? 60000 : 10000);
        if (answer == null) return;
        java.util.List<String> batteryWas = new java.util.ArrayList<>();
        String found = "", path = null, gpu = null, module = null, display = null;
        for (String line : answer.split("\n")) {
            if (line.startsWith("initd ")) found = line.substring(6).trim();
            else if (line.startsWith("cpuname ")) cpuName = line.substring(8).trim().isEmpty() ? null : line.substring(8).trim();
            else if (line.startsWith("cpucores ")) cpuCores = line.substring(9).trim().isEmpty() ? null : line.substring(9).trim();
            else if (line.startsWith("memtype")) memoryType = line.substring(7).trim().isEmpty() ? null : line.substring(7).trim();
            else if (line.startsWith("gpupath")) {
                String words = " " + line.substring(7).trim() + " ";
                path = GpuDriver.name(words.contains(" turnip ") ? GpuDriver.TURNIP
                        : words.contains(" hybris ") && words.contains(" driver ") ? GpuDriver.HYBRIS
                        : words.contains(" virgl ") ? GpuDriver.VIRGL : GpuDriver.SOFTWARE);
            }
            else if (line.startsWith("gpuname ")) gpu = line.substring(8).trim().isEmpty() ? null : gpuName(line.substring(8).trim());
            else if (line.startsWith("gpumodule ")) module = line.substring(10).trim().isEmpty() ? null : line.substring(10).trim();
            else if (line.startsWith("displaymodule ")) display = line.substring(14).trim().isEmpty() ? null : line.substring(14).trim();
            else if (line.startsWith("batterywas ")) batteryWas.add(line.substring(11));
            else if (line.equals("batteryread")) batteryRead = true;
            else if (line.equals("batterywritten")) batteryNew = false;
            else if (line.equals("status")) statusAt = now;
        }
        if (!batteryWas.isEmpty()) readBattery(batteryWas, now);
        initd = found.matches("[0-9]+") ? found : "";
        gpuPath = path;
        gpuName = gpu;
        gpuModule = module;
        displayModule = display;
        // not wanted: "trixie status" again as soon as it is
        if (!answer.contains("wanted")) statusAt = 0;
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

    /** "Adreno619v1" (KGSL) is "Adreno 619"; "Mali-T76x" (a Mali's gpuinfo,
     *  its family) is "Mali-T760"; "Mali-450 MP" is "Mali-450". */
    static String gpuName(String model) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)adreno\\s*(\\d+)").matcher(model);
        if (m.find()) return "Adreno " + m.group(1);
        if (model.matches("Mali-[A-Z]\\d+x")) return model.substring(0, model.length() - 1) + "0";
        return model.replaceFirst("(?i)\\s+MP\\d*$", "");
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
