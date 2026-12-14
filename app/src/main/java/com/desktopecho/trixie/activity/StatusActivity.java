package com.desktopecho.trixie.activity;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.desktopecho.trixie.StatsHistory;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.R;
import com.desktopecho.trixie.RootShell;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Status, from the main screen's menu: what "trixie status" prints, laid
 * out as cards (battery protection as a level bar and figures, read again
 * every 5 seconds), and five graphs of the last five minutes of the
 * processor, the memory, the GPU, the network (titled with the device's
 * address) and the storage, a value every 2 seconds. Held upright the battery's card is at the top; on its
 * side the cards are two by two. The samples are StatsHistory's, taken all the while the app's
 * process lives: the graphs are full when this opens.
 *
 * The views are made here, not in a layout:
 * which cards there are is what the command prints.
 */
public class StatusActivity extends AppCompatActivity {

    private static final int HISTORY = 60;
    private static final long BATTERY_EVERY_MS = 5000;
    // The kernel's voltage, for a device whose Android gives none
    private static final String VOLTAGE = "for f in /sys/class/power_supply/battery/voltage_now"
            + " /sys/class/power_supply/battery/batt_vol; do"
            + " [ -r $f ] && { echo \"Voltage: $(cat $f)\"; break; }; done";
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);

    private LinearLayout page;
    // where the battery's card goes: across the top, or (batteryBeside) one
    // of four beside the graphs
    private LinearLayout batterySlot;
    private boolean batteryBeside;
    private LinearLayout cards;
    private Graph cpuGraph, memGraph, gpuGraph, netGraph, diskGraph;
    private TextView gpuTitle, cpuTitle, memTitle, netTitle;
    private TextView cpuValue, cpuNote, memValue, memNote, gpuValue, gpuNote, netValue, netNote, diskValue, diskNote;
    private float density;
    private volatile boolean shown = false;
    private Thread sampler;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    public void setTheme(int resId) {
        super.setTheme(PrefStore.getTheme(this));
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PrefStore.setLocale(this);
        setTitle(R.string.menu_status);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        density = getResources().getDisplayMetrics().density;

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(color(R.attr.color_surround));
        scroll.setFillViewport(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(10);
        page.setPadding(pad, pad, pad, 0);
        // the page, not a card's text, has the focus at first: the scroll
        // view would scroll to that text
        page.setFocusableInTouchMode(true);
        page.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.addView(page, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        // Held upright: the battery's card across the top, then the five
        // graphs, where there is room the processor, the memory and the GPU
        // in a row and the network and the storage in another, else stacked.
        // On its side: the battery and the processor, the memory and the
        // GPU, the storage and the network, two by two, each row as tall as
        // the first.
        boolean landscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        boolean wide = landscape || getResources().getConfiguration().screenWidthDp >= 600;
        batterySlot = new LinearLayout(this);
        batterySlot.setOrientation(LinearLayout.VERTICAL);
        batterySlot.setVisibility(View.GONE);
        batteryBeside = landscape;
        if (!landscape)
            page.addView(batterySlot, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout graphs = new LinearLayout(this);
        graphs.setOrientation(LinearLayout.VERTICAL);
        page.addView(graphs, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout[] rows = new LinearLayout[landscape ? 3 : 2];
        for (int i = 0; i < rows.length; i++) {
            if (!wide) {
                rows[i] = graphs;
                continue;
            }
            rows[i] = new LinearLayout(this);
            rows[i].setOrientation(LinearLayout.HORIZONTAL);
            rows[i].setBaselineAligned(false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) p.topMargin = dp(10);
            graphs.addView(rows[i], p);
        }
        if (landscape) {
            rows[0].addView(batterySlot, graphParams(true, false));
            // the other rows as tall as the first, which has the battery
            final LinearLayout upper = rows[0];
            final LinearLayout[] lower = {rows[1], rows[2]};
            upper.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                for (LinearLayout row : lower)
                    if (row.getMinimumHeight() != b - t) row.post(() -> row.setMinimumHeight(b - t));
            });
        }

        // each graph its own colour: blue, green, orange, purple (with what
        // is sent in amber) and rose
        cpuGraph = new Graph(this, ContextCompat.getColor(this, R.color.action), 0);
        cpuGraph.fixedMax = 100;
        cpuValue = new TextView(this);
        cpuNote = new TextView(this);
        View cpuCard = graphCard(getString(R.string.status_cpu), cpuValue, cpuNote, cpuGraph);
        // titled with the processor's name where the container found it
        cpuTitle = (TextView) ((ViewGroup) ((ViewGroup) cpuCard).getChildAt(0)).getChildAt(0);

        memGraph = new Graph(this, ContextCompat.getColor(this, R.color.statusRunning), 0);
        memGraph.fixedMax = 100;
        memValue = new TextView(this);
        memNote = new TextView(this);
        View memCard = graphCard(getString(R.string.status_memory), memValue, memNote, memGraph);
        // titled with the memory's type where the container found it
        memTitle = (TextView) ((ViewGroup) ((ViewGroup) memCard).getChildAt(0)).getChildAt(0);

        // its load, or where its driver does not say that, its clock
        gpuGraph = new Graph(this, ContextCompat.getColor(this, R.color.graphGpu), 0);
        gpuGraph.fixedMax = 100;
        gpuValue = new TextView(this);
        gpuNote = new TextView(this);
        View gpuCard = graphCard(getString(R.string.status_gpu), gpuValue, gpuNote, gpuGraph);
        // titled with the GPU's name where its driver gives it
        gpuTitle = (TextView) ((ViewGroup) ((ViewGroup) gpuCard).getChildAt(0)).getChildAt(0);

        netGraph = new Graph(this, ContextCompat.getColor(this, R.color.graphNetwork),
                ContextCompat.getColor(this, R.color.statusBusy));
        netValue = new TextView(this);
        netNote = new TextView(this);
        View netCard = graphCard(getString(R.string.status_network), netValue, netNote, netGraph);
        // titled with the device's address on its network
        netTitle = (TextView) ((ViewGroup) ((ViewGroup) netCard).getChildAt(0)).getChildAt(0);

        // the storage the container is on
        diskGraph = new Graph(this, ContextCompat.getColor(this, R.color.graphStorage), 0);
        diskGraph.fixedMax = 100;
        diskValue = new TextView(this);
        diskNote = new TextView(this);
        View diskCard = graphCard(getString(R.string.status_filesystems), diskValue, diskNote, diskGraph);

        if (landscape) {
            rows[0].addView(cpuCard, graphParams(true, true));
            rows[1].addView(memCard, graphParams(true, false));
            rows[1].addView(gpuCard, graphParams(true, true));
            rows[2].addView(diskCard, graphParams(true, false));
            rows[2].addView(netCard, graphParams(true, true));
        } else {
            rows[0].addView(cpuCard, graphParams(wide, false));
            rows[0].addView(memCard, graphParams(wide, true));
            rows[0].addView(gpuCard, graphParams(wide, true));
            rows[1].addView(netCard, graphParams(wide, !wide));
            rows[1].addView(diskCard, graphParams(wide, true));
        }

        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        page.addView(cards, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        shown = true;
        readStatus();
        StatsHistory.start(getApplicationContext());
        StatsHistory.setListener(() -> ui.post(this::showHistory));
        showHistory();
        sampler = new Thread() {
            @Override
            public void run() {
                sample();
            }
        };
        sampler.start();
    }

    @Override
    protected void onPause() {
        shown = false;
        StatsHistory.setListener(null);
        if (sampler != null) sampler.interrupt();
        super.onPause();
    }

    // ---- the graphs ----

    /** The battery's card, read again every BATTERY_EVERY_MS while this is shown. */
    private void sample() {
        final String bin = PrefStore.getBinDir(this);
        while (shown) {
            try {
                Thread.sleep(BATTERY_EVERY_MS);
            } catch (InterruptedException e) {
                return;
            }
            if (batteryLevel == null) continue;
            final String battery = RootShell.run("\"" + bin + "/busybox\" sh \"" + bin + "/trixie-battery\" --status; " + VOLTAGE, 10000);
            if (battery != null) ui.post(() -> {
                if (shown) showBattery(battery);
            });
        }
    }

    private final float[] cpuA = new float[HISTORY], memA = new float[HISTORY], gpuA = new float[HISTORY],
            diskA = new float[HISTORY],
            downA = new float[HISTORY], upA = new float[HISTORY], none = new float[HISTORY];

    /** The graphs and their figures from StatsHistory's samples: a value
     *  for each sample after the first, from it and the one before. */
    private void showHistory() {
        if (!shown) return;
        StatsHistory.Sample[] all = StatsHistory.snapshot();
        if (all.length == 0) return;
        int from = Math.max(1, all.length - HISTORY), n = 0;
        float cpu = -1, down = -1, up = -1;
        for (int i = from; i < all.length; i++, n++) {
            StatsHistory.Sample was = all[i - 1], now = all[i];
            cpu = 0;
            if (now.cpuTotal > was.cpuTotal) {
                cpu = 100f * (1f - (float) (now.cpuIdle - was.cpuIdle) / (now.cpuTotal - was.cpuTotal));
                cpu = Math.max(0, Math.min(100, cpu));
            }
            float seconds = Math.max(1, now.at - was.at) / 1000f;
            down = Math.max(0, now.rx - was.rx) / seconds;
            up = Math.max(0, now.tx - was.tx) / seconds;
            cpuA[n] = cpu;
            downA[n] = down;
            upA[n] = up;
            memA[n] = now.memTotalKb > 0 ? 100f * now.memUsedKb / now.memTotalKb : 0;
            diskA[n] = now.diskTotal > 0 ? 100f * now.diskUsed / now.diskTotal : 0;
            gpuA[n] = gpuPercent(now);
        }
        cpuGraph.set(cpuA, none, n);
        memGraph.set(memA, none, n);
        netGraph.set(downA, upA, n);
        diskGraph.set(diskA, none, n);
        // where the newest sample has the GPU's load, the graph is of the
        // load alone, from the first sample of the run that has it: before
        // a Status opened, a Mali whose load comes from its job trace had
        // only its clock, which is another measure
        int k = n;
        if (n > 0 && all[all.length - 1].gpuLoad >= 0) {
            k = 0;
            while (k < n && all[all.length - 1 - k].gpuLoad >= 0) k++;
            System.arraycopy(gpuA, n - k, gpuA, 0, k);
        }
        gpuGraph.set(gpuA, none, k);
        StatsHistory.Sample last = all[all.length - 1];
        if (cpu >= 0) {
            cpuValue.setText(String.format(Locale.US, "%.0f%%", cpu));
            String cores = StatsHistory.cpuCores();
            cpuNote.setText(cores != null ? cores
                    : getString(R.string.status_cores, Runtime.getRuntime().availableProcessors()));
            if (StatsHistory.cpuName() != null) cpuTitle.setText(StatsHistory.cpuName());
        }
        if (StatsHistory.memoryType() != null) memTitle.setText(StatsHistory.memoryType());
        if (last.memTotalKb > 0) {
            memValue.setText(megabytes(last.memUsedKb) + " / " + megabytes(last.memTotalKb));
            memNote.setText(last.swapTotalKb > 0
                    ? getString(R.string.status_swap) + "  " + megabytes(last.swapUsedKb) + " / " + megabytes(last.swapTotalKb)
                    : " ");
        }
        String ip = address(this);
        netTitle.setText(ip != null ? getString(R.string.status_network) + " \u00b7 " + ip
                : getString(R.string.status_network));
        if (down >= 0) {
            netValue.setText("↓ " + rate(down) + "   ↑ " + rate(up));
            netNote.setText(getString(R.string.status_total) + "  ↓ " + megabytes(last.rx / 1024)
                    + "   ↑ " + megabytes(last.tx / 1024));
        }
        // the way the container draws, and the GPU: "Turnip · Adreno 619"
        String path = StatsHistory.gpuPath();
        String title = path != null && last.gpuName != null ? path + " \u00b7 " + last.gpuName
                : path != null ? path : last.gpuName;
        if (title != null) gpuTitle.setText(title);
        if (last.gpuLoad >= 0) gpuValue.setText(last.gpuLoad + "%");
        else if (last.gpuClock > 0) gpuValue.setText(megahertz(last.gpuClock));
        String clock = last.gpuClock <= 0 ? null : last.gpuMax > 0
                ? megahertz(last.gpuClock) + " / " + megahertz(last.gpuMax) : megahertz(last.gpuClock);
        // its load as the value, its clock under it; or the clock as the
        // value, and that it is the clock under it
        gpuNote.setText(last.gpuLoad >= 0 ? (clock != null ? clock : " ")
                : last.gpuClock > 0 ? getString(R.string.status_gpu_clock, last.gpuMax > 0 ? megahertz(last.gpuMax) : "\u2013")
                : getString(R.string.status_gpu_unknown));
        if (last.diskTotal > 0) {
            diskValue.setText(megabytes(last.diskUsed / 1024) + " / " + megabytes(last.diskTotal / 1024));
            diskNote.setText(String.format(Locale.US, "%.0f%%", 100f * last.diskUsed / last.diskTotal));
        }
    }

    private static long number(String word) {
        try {
            return Long.parseLong(word);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The GPU's load, or where its driver does not say that, its clock
     *  as a share of its highest; 0 where neither is said. */
    private static float gpuPercent(StatsHistory.Sample s) {
        if (s.gpuLoad >= 0) return s.gpuLoad;
        if (s.gpuClock > 0 && s.gpuMax > 0) return Math.min(100, 100f * s.gpuClock / s.gpuMax);
        return 0;
    }

    private static String megahertz(long hz) {
        return (hz / 1000000) + " MHz";
    }

    private static String megabytes(long kb) {
        if (kb >= 10 * 1024 * 1024) return String.format(Locale.US, "%.0f GB", kb / 1048576f);
        if (kb >= 1024 * 1024) return String.format(Locale.US, "%.1f GB", kb / 1048576f);
        return (kb / 1024) + " MB";
    }

    private static String rate(float bytes) {
        if (bytes >= 1048576f) return String.format(Locale.US, "%.1f MB/s", bytes / 1048576f);
        if (bytes >= 1024f) return String.format(Locale.US, "%.0f kB/s", bytes / 1024f);
        return String.format(Locale.US, "%.0f B/s", bytes);
    }

    /** HISTORY of one or two values as lines, the first filled below. */
    private static class Graph extends View {
        private final float[] a = new float[HISTORY];
        private final float[] b = new float[HISTORY];
        private int count = 0;
        private final boolean two;
        float fixedMax = 0;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint second = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint();
        private final Path path = new Path();

        Graph(Context c, int color, int secondColor) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            two = secondColor != 0;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(1.5f * d);
            line.setColor(color);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor((color & 0x00FFFFFF) | 0x33000000);
            second.setStyle(Paint.Style.STROKE);
            second.setStrokeWidth(1.5f * d);
            second.setColor(secondColor);
            grid.setColor(0x22808080);
            grid.setStrokeWidth(Math.max(1, d / 2));
        }

        /** The first N of FIRST and OTHER, oldest first, in place of what is drawn. */
        void set(float[] first, float[] other, int n) {
            count = Math.min(n, HISTORY);
            System.arraycopy(first, 0, a, 0, count);
            System.arraycopy(other, 0, b, 0, count);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            for (int i = 1; i < 4; i++) canvas.drawLine(0, h * i / 4f, w, h * i / 4f, grid);
            if (count < 2) return;
            float max = fixedMax;
            if (max <= 0) {
                // at least 10 kB/s, so that an idle network draws a flat line
                max = 10240;
                for (int i = 0; i < count; i++) max = Math.max(max, Math.max(a[i], b[i]));
            }
            float top = line.getStrokeWidth();
            float step = (float) w / (HISTORY - 1);
            float x0 = w - step * (count - 1);
            path.reset();
            for (int i = 0; i < count; i++) {
                float y = h - (h - top) * Math.min(1, a[i] / max);
                if (i == 0) path.moveTo(x0, y);
                else path.lineTo(x0 + step * i, y);
            }
            canvas.drawPath(path, line);
            path.lineTo(w, h);
            path.lineTo(x0, h);
            path.close();
            canvas.drawPath(path, fill);
            if (!two) return;
            path.reset();
            for (int i = 0; i < count; i++) {
                float y = h - (h - top) * Math.min(1, b[i] / max);
                if (i == 0) path.moveTo(x0, y);
                else path.lineTo(x0 + step * i, y);
            }
            canvas.drawPath(path, second);
        }
    }

    // ---- what "trixie status" prints ----

    private void readStatus() {
        final String bin = PrefStore.getBinDir(this);
        final String env = PrefStore.getEnvDir(this);
        new Thread() {
            @Override
            public void run() {
                final String answer = RootShell.run("cd \"" + env + "\"; PATH=\"" + bin + ":$PATH\"; \"" + bin + "/trixie\" status; " + VOLTAGE, 60000);
                ui.post(() -> {
                    if (shown && answer != null) show(answer);
                });
            }
        }.start();
    }

    /**
     * The printed status is lines of "Name: value", headings ("Name: " with
     * nothing after it), a component's state (":: name ... state") and list
     * items ("* item"). The values before the first heading are the System
     * card; each heading starts a card of its own, Battery protection's put
     * first. Memory and Swap are left out, as the graphs say them.
     */
    private void show(String answer) {
        cards.removeAllViews();
        batterySlot.removeAllViews();
        batterySlot.setVisibility(View.GONE);
        batteryLevel = null;
        String title = getString(R.string.status_system);
        boolean system = true;
        List<String[]> pairs = new ArrayList<>();
        List<String[]> states = new ArrayList<>();
        List<String> items = new ArrayList<>();
        // "End:" is a last heading, which puts the last card on the page
        for (String raw : (answer + "\nEnd:").split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("Voltage: ")) {
                long v = number(line.substring(9).trim());
                if (v > 100000) v /= 1000;
                if (v > 0) kernelMillivolts = v;
                continue;
            }
            if (line.startsWith(":: ")) {
                int dots = line.indexOf(" ... ");
                states.add(new String[]{dots > 0 ? line.substring(3, dots) : line.substring(3),
                        dots > 0 ? line.substring(dots + 5).trim() : ""});
                continue;
            }
            if (line.startsWith("* ")) {
                items.add(line.substring(2));
                continue;
            }
            int colon = line.indexOf(':');
            if (colon > 0 && colon == line.length() - 1) {
                section(title, system, pairs, states, items);
                title = line.substring(0, colon);
                system = false;
                pairs = new ArrayList<>();
                states = new ArrayList<>();
                items = new ArrayList<>();
            } else if (colon > 0 && line.charAt(colon + 1) == ' ') {
                String name = line.substring(0, colon);
                // and binfmt_misc is not shown
                if (name.equals("Memory") || name.equals("Swap") || name.equals("Support binfmt_misc"))
                    continue;
                pairs.add(new String[]{name, line.substring(colon + 2).trim()});
            } else {
                items.add(line);
            }
        }
        // room below the last card
        View end = new View(this);
        cards.addView(end, new LinearLayout.LayoutParams(1, dp(10)));
    }

    private void section(String title, boolean system, List<String[]> pairs, List<String[]> states,
                         List<String> items) {
        if (pairs.isEmpty() && states.isEmpty() && items.isEmpty()) return;
        if (title.startsWith("Battery protection")) {
            LinearLayout box = box();
            TextView heading = heading(title);
            heading.setPadding(0, 0, 0, dp(4));
            box.addView(heading);
            LinearLayout.LayoutParams p = batteryBeside
                    ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1)
                    : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                                    ViewGroup.LayoutParams.WRAP_CONTENT);
            if (!batteryBeside) p.bottomMargin = dp(10);
            batterySlot.addView(box, p);
            batterySlot.setVisibility(View.VISIBLE);
            batteryCard(box);
            StringBuilder lines = new StringBuilder();
            for (String item : items) lines.append(item).append('\n');
            showBattery(lines.toString());
            return;
        }
        LinearLayout card = card(title, -1);
        if (system) systemCard(card, pairs);
        else for (String[] pair : pairs) card.addView(pair(pair[0], pair[1]));
        // a component: its name, and its state as a badge
        for (String[] state : states) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));
            TextView name = new TextView(this);
            name.setText(state[0]);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            name.setTextColor(color(R.attr.color_console_text));
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            row.addView(badge(state[1], stateColor(state[1])));
            card.addView(row);
        }
        // a list (the mounted parts): each a chip
        if (!items.isEmpty()) {
            Flow flow = new Flow(this, dp(6));
            for (String item : items) flow.addView(chip(item, true));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            p.topMargin = dp(4);
            card.addView(flow, p);
        }
    }

    // The device as a headline with its Android and architecture under it,
    // the installed system and the kernel each under its name, SELinux and
    // loop devices as badges, the file systems as chips.
    private void systemCard(LinearLayout card, List<String[]> pairs) {
        String device = null, release = null, arch = null;
        List<String[]> rest = new ArrayList<>();
        for (String[] pair : pairs) {
            if (pair[0].equals("Device")) device = pair[1];
            else if (pair[0].equals("Android")) release = pair[1];
            else if (pair[0].equals("Architecture")) arch = pair[1];
            else rest.add(pair);
        }
        if (device != null) {
            TextView head = new TextView(this);
            head.setText(device);
            head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
            head.setTypeface(LIGHT);
            head.setTextColor(color(R.attr.color_console_text));
            card.addView(head);
        }
        String under = (release != null ? "Android " + release : "")
                + (release != null && arch != null ? "  \u00b7  " : "") + (arch != null ? arch : "");
        if (!under.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(under);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            sub.setTextColor(color(R.attr.color_console_text));
            sub.setTypeface(MEDIUM);
            sub.setPadding(0, 0, 0, dp(6));
            card.addView(sub);
        }
        Flow badges = new Flow(this, dp(6));
        for (String[] pair : rest) {
            switch (pair[0]) {
                case "Installed system":
                case "Kernel":
                    card.addView(stacked(pair[0], pair[1]));
                    break;
                case "SELinux":
                    badges.addView(badge(pair[0] + " " + pair[1],
                            ContextCompat.getColor(this, R.color.statusIdle)));
                    break;
                case "Loop devices":
                    badges.addView(badge(pair[0] + ": " + pair[1], stateColor(pair[1])));
                    break;
                case "Supported FS":
                    card.addView(small(getString(R.string.status_filesystems)));
                    Flow fs = new Flow(this, dp(6));
                    for (String one : pair[1].split("\\s+")) fs.addView(chip(one, false));
                    card.addView(fs);
                    break;
                default:
                    card.addView(pair(pair[0], pair[1]));
            }
        }
        if (badges.getChildCount() > 0) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            p.topMargin = dp(10);
            card.addView(badges, p);
        }
    }

    private TextView small(String name) {
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        n.setTextColor(color(android.R.attr.textColorSecondary));
        n.setPadding(0, dp(8), 0, dp(4));
        return n;
    }

    // A small name with its value under it
    private View stacked(String name, String value) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView n = small(name);
        n.setPadding(0, dp(8), 0, 0);
        box.addView(n);
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        v.setTypeface(MEDIUM);
        v.setTextColor(color(R.attr.color_console_text));
        v.setTextIsSelectable(true);
        box.addView(v);
        return box;
    }

    private TextView pill(String text, int background, int textColor) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTextColor(textColor);
        t.setSingleLine(true);
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(dp(12));
        t.setBackground(shape);
        return t;
    }

    // A state in its colour, on a faint ground of that colour
    private TextView badge(String text, int tint) {
        TextView t = pill("\u25cf  " + text, (tint & 0x00FFFFFF) | 0x26000000, color(R.attr.color_console_text));
        android.text.SpannableString s = new android.text.SpannableString(t.getText());
        s.setSpan(new android.text.style.ForegroundColorSpan(tint), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(s);
        t.setTypeface(MEDIUM);
        return t;
    }

    private TextView chip(String text, boolean mono) {
        TextView t = pill(text, 0x22808080, color(R.attr.color_console_text));
        if (mono) t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    /** Its children in rows, as many in each as fit, a gap between them. */
    private static class Flow extends ViewGroup {
        private final int gap;

        Flow(Context c, int gap) {
            super(c);
            this.gap = gap;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int x = 0, y = 0, row = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (x > 0 && x + child.getMeasuredWidth() > width) {
                    x = 0;
                    y += row + gap;
                    row = 0;
                }
                x += child.getMeasuredWidth() + gap;
                row = Math.max(row, child.getMeasuredHeight());
            }
            setMeasuredDimension(width, y + row);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l, x = 0, y = 0, row = 0;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                int w = child.getMeasuredWidth(), h = child.getMeasuredHeight();
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += row + gap;
                    row = 0;
                }
                if (rtl) child.layout(width - x - w, y, width - x, y + h);
                else child.layout(x, y, x + w, y + h);
                x += w + gap;
                row = Math.max(row, h);
            }
        }
    }

    // ---- battery protection ----
    //
    // What "trixie-battery --status" prints, read again every 5 seconds:
    //   Battery: 35%, Charging, 36 °C, current 62
    //   Protection: on, charging pauses at 50% and resumes at 30%  (or "off")
    //   Running: yes
    //   Switch D: PATH ON OFF
    //   Charging: allowed  (or "paused (...)")
    // or "No battery". The voltage and the power's source are Android's.

    private TextView batteryLevel, batteryState, batteryRule, batterySwitches;
    private TextView batteryTemperature, batteryCurrent, batteryVoltage, batterySource;
    private BatteryBar batteryBar;
    private View batteryTiles;
    private long kernelMillivolts = 0;

    private void batteryCard(LinearLayout card) {
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        batteryLevel = new TextView(this);
        batteryLevel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44);
        batteryLevel.setTypeface(LIGHT);
        batteryLevel.setTextColor(color(R.attr.color_console_text));
        batteryLevel.setIncludeFontPadding(false);
        top.addView(batteryLevel);
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        batteryState = new TextView(this);
        batteryState.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        batteryState.setTypeface(MEDIUM);
        batteryState.setTextColor(color(R.attr.color_console_text));
        words.addView(batteryState);
        batteryRule = new TextView(this);
        batteryRule.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        batteryRule.setTextColor(color(android.R.attr.textColorSecondary));
        words.addView(batteryRule);
        LinearLayout.LayoutParams w = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        w.setMarginStart(dp(16));
        top.addView(words, w);
        card.addView(top);

        batteryBar = new BatteryBar(this, color(android.R.attr.textColorSecondary));
        LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        b.topMargin = dp(10);
        card.addView(batteryBar, b);

        LinearLayout tiles = new LinearLayout(this);
        tiles.setOrientation(LinearLayout.HORIZONTAL);
        tiles.setBaselineAligned(false);
        batteryTemperature = tile(tiles, getString(R.string.status_battery_temperature));
        batteryCurrent = tile(tiles, getString(R.string.status_battery_current));
        batteryVoltage = tile(tiles, getString(R.string.status_battery_voltage));
        batterySource = tile(tiles, getString(R.string.status_battery_source));
        LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        t.topMargin = dp(8);
        card.addView(tiles, t);
        batteryTiles = tiles;

        batterySwitches = new TextView(this);
        batterySwitches.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        batterySwitches.setTextColor(color(android.R.attr.textColorSecondary));
        batterySwitches.setTextIsSelectable(true);
        LinearLayout.LayoutParams s = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        s.topMargin = dp(10);
        card.addView(batterySwitches, s);
    }

    // A small name over its value, one of four in a row
    private TextView tile(LinearLayout row, String name) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        n.setTextColor(color(android.R.attr.textColorSecondary));
        n.setSingleLine(true);
        tile.addView(n);
        TextView v = new TextView(this);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        v.setTypeface(MEDIUM);
        v.setTextColor(color(R.attr.color_console_text));
        v.setSingleLine(true);
        v.setText("\u2013");
        tile.addView(v);
        row.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return v;
    }

    private static int percent(String text, String before) {
        int at = text.indexOf(before);
        if (at < 0) return -1;
        int end = text.indexOf('%', at);
        if (end < 0) return -1;
        try {
            return Integer.parseInt(text.substring(at + before.length(), end).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void showBattery(String lines) {
        if (batteryLevel == null) return;
        int level = -1, pause = -1, resume = -1;
        String state = "", running = "", charging = "";
        boolean on = false;
        StringBuilder switches = new StringBuilder();
        for (String raw : lines.split("\n")) {
            String line = raw.trim();
            if (line.startsWith("* ")) line = line.substring(2);
            if (line.startsWith("Battery: ")) {
                String[] part = line.substring(9).split(", ");
                level = percent(part[0] + " ", "");
                if (part.length > 1) state = part[1];
                if (part.length > 2) batteryTemperature.setText(part[2]);
                // without its sign, which kernels give either way round for
                // the same direction: the state says which way it flows
                if (part.length > 3 && part[3].length() > 8)
                    batteryCurrent.setText(part[3].substring(8).trim().replaceFirst("^[-+]", "") + " mA");
            } else if (line.startsWith("Protection: ")) {
                on = line.startsWith("Protection: on");
                pause = percent(line, "pauses at ");
                resume = percent(line, "resumes at ");
            } else if (line.startsWith("Running: ")) {
                running = line.substring(9);
            } else if (line.startsWith("Charging: ")) {
                charging = line.substring(10);
            } else if (line.startsWith("Switch ")) {
                if (switches.length() > 0) switches.append('\n');
                switches.append(line);
            } else if (line.startsWith("Voltage: ")) {
                // microvolts, as Linux says, or millivolts
                long v = number(line.substring(9).trim());
                if (v > 100000) v /= 1000;
                if (v > 0) kernelMillivolts = v;
            } else if (line.equals("No battery")) {
                state = line;
            }
        }
        // a device without a battery (a TV box): that said, and nothing else
        boolean none = state.equals("No battery");
        batteryLevel.setVisibility(none ? View.GONE : View.VISIBLE);
        batteryBar.setVisibility(none ? View.GONE : View.VISIBLE);
        batteryTiles.setVisibility(none ? View.GONE : View.VISIBLE);
        batteryRule.setVisibility(none ? View.GONE : View.VISIBLE);
        boolean paused = charging.startsWith("paused");
        int tint = ContextCompat.getColor(this, paused ? R.color.statusBusy
                : state.equals("Charging") || state.equals("Full") ? R.color.statusRunning
                : R.color.statusIdle);
        batteryLevel.setText(level >= 0 ? level + "%" : "\u2013");
        android.text.SpannableString s = new android.text.SpannableString(
                "\u25cf  " + (paused ? getString(R.string.status_battery_paused) : state));
        s.setSpan(new android.text.style.ForegroundColorSpan(tint), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        batteryState.setText(s);
        String rule;
        if (!on) rule = getString(R.string.status_battery_off);
        else if (pause >= 0 && resume >= 0) rule = getString(R.string.status_battery_on, pause, resume);
        else rule = "";
        if (on && running.equals("no")) rule += "\n" + getString(R.string.status_battery_not_running);
        batteryRule.setText(rule);
        batteryBar.set(level, on ? resume : -1, on ? pause : -1, tint);
        batterySwitches.setText(switches);
        batterySwitches.setVisibility(switches.length() > 0 ? View.VISIBLE : View.GONE);

        // Android's own figures: the voltage and where the power comes from
        android.content.Intent now = registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (now != null) {
            int mv = now.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, 0);
            if (mv <= 0) mv = (int) kernelMillivolts;
            if (mv > 0) batteryVoltage.setText(String.format(Locale.US, "%.2f V", mv >= 1000 ? mv / 1000f : mv));
            int plugged = now.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0);
            batterySource.setText(plugged == android.os.BatteryManager.BATTERY_PLUGGED_AC ? "AC"
                    : plugged == android.os.BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                    : plugged == android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS ? getString(R.string.status_battery_wireless)
                    : getString(R.string.status_battery_none));
        }
    }

    /**
     * The battery's level as a bar in three colours, with the two levels
     * protection keeps it between (the one charging resumes at and the one
     * it pauses at) marked on it and named under it.
     */
    private static class BatteryBar extends View {
        private int level = -1, low = -1, high = -1;
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private static final int GREEN = 0xFF3DB489, BLUE = 0xFF4F86D9, YELLOW = 0xFFE8C33A;
        private final Paint zone = new Paint();
        private final Path round = new Path();
        private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();
        private final float d;

        BatteryBar(Context c, int textColor) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            track.setColor(0x33808080);
            mark.setColor(textColor);
            mark.setStrokeWidth(Math.max(1, d));
            label.setColor(textColor);
            label.setTextSize(13 * c.getResources().getDisplayMetrics().scaledDensity);
            label.setTextAlign(Paint.Align.CENTER);
        }

        void set(int level, int low, int high, int color) {
            this.level = level;
            this.low = low;
            this.high = high;
            fill.setColor(color);
            invalidate();
        }

        // The bar is three zones: blue up to the level charging resumes
        // at, green from there to the level it pauses at, yellow above. Each
        // is strong up to the battery's level and faint beyond it. Without
        // protection there are no zones: the bar is the state's colour.
        private void zones(Canvas canvas, float w, float top, float bar, int alpha) {
            if (low >= 0 && high > low) {
                float a = w * low / 100f, b = w * high / 100f;
                zone.setColor(BLUE);
                zone.setAlpha(alpha);
                canvas.drawRect(0, top, a, top + bar, zone);
                zone.setColor(GREEN);
                zone.setAlpha(alpha);
                canvas.drawRect(a, top, b, top + bar, zone);
                zone.setColor(YELLOW);
                zone.setAlpha(alpha);
                canvas.drawRect(b, top, w, top + bar, zone);
            } else {
                zone.setColor(fill.getColor());
                zone.setAlpha(alpha);
                canvas.drawRect(0, top, w, top + bar, zone);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), bar = 14 * d, top = 4 * d, r = bar / 2;
            box.set(0, top, w, top + bar);
            round.reset();
            round.addRoundRect(box, r, r, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(round);
            canvas.drawRect(box, track);
            zones(canvas, w, top, bar, 0x1E);
            if (level > 0) {
                canvas.clipRect(0, 0, w * Math.min(100, level) / 100f, getHeight());
                zones(canvas, w, top, bar, 0xFF);
            }
            canvas.restore();
            if (low >= 0 && high > low) {
                for (int at : new int[]{low, high}) {
                    float x = w * at / 100f;
                    canvas.drawLine(x, top - 3 * d, x, top + bar + 3 * d, mark);
                    float half = label.measureText(at + "%") / 2;
                    canvas.drawText(at + "%", Math.max(half, Math.min(w - half, x)),
                            top + bar + 5 * d - label.ascent(), label);
                }
            }
        }
    }

    private int stateColor(String state) {
        switch (state) {
            case "started":
            case "in use":
            case "yes":
                return ContextCompat.getColor(this, R.color.statusRunning);
            case "stopped":
            case "not used":
                return ContextCompat.getColor(this, R.color.statusIdle);
            default:
                return ContextCompat.getColor(this, R.color.statusBusy);
        }
    }

    // ---- the views ----

    private int dp(float v) {
        return Math.round(v * density);
    }

    private int color(int attr) {
        TypedValue value = new TypedValue();
        getTheme().resolveAttribute(attr, value, true);
        return value.resourceId != 0 ? ContextCompat.getColor(this, value.resourceId) : value.data;
    }

    private LinearLayout box() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.console_frame);
        box.setPadding(dp(14), dp(12), dp(14), dp(12));
        return box;
    }

    private TextView heading(String title) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(color(android.R.attr.textColorSecondary));
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    private LinearLayout.LayoutParams graphParams(boolean wide, boolean gap) {
        LinearLayout.LayoutParams p = wide
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (gap && wide) p.setMarginStart(dp(10));
        if (gap && !wide) p.topMargin = dp(10);
        return p;
    }

    /**
     * The device's address on the network Android uses, IPv4 before IPv6
     * (an IPv6 one that is not the link's own); before Android 6, which
     * cannot say which network that is, the first such address of an
     * interface that is up. Null with no network.
     */
    static String address(Context context) {
        List<java.net.InetAddress> found = new ArrayList<>();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                        context.getSystemService(Context.CONNECTIVITY_SERVICE);
                android.net.LinkProperties link = cm == null ? null : cm.getLinkProperties(cm.getActiveNetwork());
                if (link != null)
                    for (android.net.LinkAddress a : link.getLinkAddresses()) found.add(a.getAddress());
            } else {
                for (java.net.NetworkInterface n : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces()))
                    if (n.isUp() && !n.isLoopback())
                        found.addAll(java.util.Collections.list(n.getInetAddresses()));
            }
        } catch (Exception e) {
            return null;
        }
        java.net.InetAddress six = null;
        for (java.net.InetAddress a : found) {
            if (a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
            if (a instanceof java.net.Inet4Address) return a.getHostAddress();
            if (six == null) six = a;
        }
        if (six == null) return null;
        String text = six.getHostAddress();
        int zone = text.indexOf('%');
        return zone < 0 ? text : text.substring(0, zone);
    }

    private View graphCard(String title, TextView value, TextView note, Graph graph) {
        LinearLayout box = box();
        LinearLayout top = new LinearLayout(this);
        // side by side the cards are narrow: the value goes under the title
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        top.setOrientation(wide ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!wide) top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(heading(title), wide
                ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        value.setTypeface(MEDIUM);
        value.setTextColor(color(R.attr.color_console_text));
        value.setSingleLine(true);
        value.setText("–");
        top.addView(value);
        box.addView(top);
        // at least so tall, and taller where its card is stretched to its row
        graph.setMinimumHeight(dp(56));
        LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        g.topMargin = dp(8);
        box.addView(graph, g);
        if (note != null) {
            note.setText(" ");
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            note.setEllipsize(android.text.TextUtils.TruncateAt.END);
            note.setTextColor(color(android.R.attr.textColorSecondary));
            note.setSingleLine(true);
            LinearLayout.LayoutParams n = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            n.topMargin = dp(6);
            box.addView(note, n);
        }
        return box;
    }

    // A card with its title, added last or (at >= 0) at that place
    private LinearLayout card(String title, int at) {
        LinearLayout box = box();
        TextView t = heading(title);
        t.setPadding(0, 0, 0, dp(4));
        box.addView(t);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(10);
        cards.addView(box, at, p);
        return box;
    }

    // A name at the start and its value at the end
    private View pair(String name, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(5), 0, dp(5));
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        n.setTextColor(color(android.R.attr.textColorSecondary));
        row.addView(n, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        v.setTextColor(color(R.attr.color_console_text));
        v.setTypeface(MEDIUM);
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        p.setMarginStart(dp(16));
        row.addView(v, p);
        return row;
    }

}
