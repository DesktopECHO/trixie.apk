package com.desktopecho.trixie.activity;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import android.Manifest;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.MenuItem;
import android.view.View;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.ActionBarDrawerToggle;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.desktopecho.trixie.DesktopClient;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.Logger;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.R;
import com.desktopecho.trixie.RootShell;
import com.desktopecho.trixie.UpdateEnvTask;
import com.desktopecho.trixie.receiver.NetworkReceiver;
import com.desktopecho.trixie.receiver.PowerReceiver;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_WRITE_STORAGE = 112;
    private static TextView output;
    private static ScrollView scroll;

    private DrawerLayout drawer;

    // In the bar after the title: what the container does, and the device's
    // address. Whether a look at the container is under way.
    private TextView titleView;
    private TextView statusView;
    private volatile boolean desktopCheck = false;

    /**
     * The title is shown by the bar's own view (action_bar_main), which
     * also holds the status.
     */
    @Override
    protected void onTitleChanged(CharSequence title, int color) {
        super.onTitleChanged(title, color);
        if (titleView != null) titleView.setText(title);
    }

    private volatile boolean desktopGone = false;

    /**
     * Below the console are two buttons. The wide one is the action of the
     * moment: Install while nothing is installed at the installation path,
     * else Desktop, which can be tapped only while the container's
     * xrdp-sesman runs, as there is no desktop to open without it. The
     * other starts the container while it does not run and stops it while
     * it does; the container runs while its init (initd) or its xrdp-sesman
     * does. All of that is root's to see, so a root shell looks (every few
     * seconds, the answer a moment later from another thread). Until a look
     * has answered, the button reads START. While the container is being
     * started, stopped or installed (ExecService) it cannot be tapped, and
     * stays so until a look taken after that has answered: the last one is
     * of the container as it was. The bar says the same in a word, with the
     * device's address.
     */
    private boolean containerKnown = false;
    private boolean containerUp = false;
    private boolean desktopUp = false;
    private boolean installed = true;
    private boolean changingAtLook = false;
    private String address;

    /**
     * The tricerasplash covers this screen while the container starts and
     * the desktop is to open by itself, as every start opens it: the triceratops
     * and, under it, what the console says, until the desktop's client
     * takes over with the same. A tap on it shows the app again; so does a
     * start that ended without the desktop, SPLASH_LEFT_MS later.
     */
    private static final long SPLASH_LEFT_MS = 15000;
    private com.freerdp.freerdpcore.presentation.Tricerasplash startSplash;
    private final Runnable splashGone = this::hideStartSplash;
    private boolean splashLeaving;
    private boolean splashTapped;
    private int barsBefore;

    private void showStartSplash() {
        // only with Trixie.apk Launcher
        if (startSplash != null || !com.freerdp.freerdpcore.presentation.Tricerasplash.isWanted()) return;
        com.freerdp.freerdpcore.presentation.Tricerasplash.setConsoleSize(PrefStore.getFontSize(this));
        startSplash = new com.freerdp.freerdpcore.presentation.Tricerasplash(this);
        startSplash.setOnClickListener(v -> {
            // tapped away: not shown again for this start
            splashTapped = true;
            hideStartSplash();
        });
        // over the whole window, its bar too, and Android's bars hidden as
        // the desktop's client hides them: the screen is black but for it
        // (without the LAYOUT flags: they would lay the app out under those
        // bars, AppCompat then moves the app's own bar clear of them, and on
        // Android 11 and newer leaves it there once they are shown again)
        android.view.View decor = getWindow().getDecorView();
        ((android.view.ViewGroup) decor).addView(startSplash, new android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        barsBefore = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        Logger.show();
    }

    private void hideStartSplash() {
        stateHandler.removeCallbacks(splashGone);
        splashLeaving = false;
        if (startSplash == null) return;
        android.view.ViewParent parent = startSplash.getParent();
        if (parent instanceof android.view.ViewGroup)
            ((android.view.ViewGroup) parent).removeView(startSplash);
        startSplash = null;
        getWindow().getDecorView().setSystemUiVisibility(barsBefore);
    }

    private void showButtons() {
        boolean changing = com.desktopecho.trixie.ExecService.isChanging();
        if (changing) changingAtLook = true;
        boolean busy = changing || changingAtLook;
        // a start begun while this screen is up (at boot, once root is
        // there) is under the tricerasplash like one begun here
        if (!com.desktopecho.trixie.ExecService.isStarting()) splashTapped = false;
        else if (startSplash == null && !splashTapped) showStartSplash();
        // the start has ended: the desktop opens, or the app shows again
        if (startSplash != null && !splashLeaving && !busy
                && !com.desktopecho.trixie.ExecService.isStarting()) {
            splashLeaving = true;
            stateHandler.postDelayed(splashGone, SPLASH_LEFT_MS);
        }
        boolean up = containerKnown && containerUp;

        View primary = findViewById(R.id.primaryButton);
        View toggle = findViewById(R.id.toggleButton);
        if (primary == null || toggle == null) return;
        TextView primaryText = findViewById(R.id.primaryText);
        TextView toggleText = findViewById(R.id.toggleText);
        if (installed) {
            primaryText.setText(R.string.nav_desktop);
            setIcon(R.id.primaryIcon, R.drawable.ic_desktop_24dp, true);
            primary.setOnClickListener(v -> DesktopClient.start(this));
            enable(primary, desktopUp);
        } else {
            primaryText.setText(R.string.menu_install);
            setIcon(R.id.primaryIcon, R.drawable.ic_download_24dp, true);
            primary.setOnClickListener(v -> containerDeploy());
            enable(primary, !busy);
        }
        toggleText.setText(up ? R.string.menu_stop : R.string.menu_start);
        setIcon(R.id.toggleIcon, up ? R.drawable.ic_stop_24dp : R.drawable.ic_play_arrow_24dp, false);
        toggle.setOnClickListener(up ? this::containerStop : this::containerStart);
        // held, Stop restarts the container: it stops and starts again
        toggle.setOnLongClickListener(up ? v -> {
            containerRestart(v);
            return true;
        } : null);
        toggle.setLongClickable(up);
        enable(toggle, !busy && installed);

        if (statusView == null) return;
        int word = 0;
        int color = R.color.statusIdle;
        if (busy) {
            word = R.string.status_working;
            color = R.color.statusBusy;
        } else if (!installed) {
            word = R.string.status_not_installed;
        } else if (up) {
            word = R.string.status_running;
            color = R.color.statusRunning;
        } else if (containerKnown) {
            word = R.string.status_stopped;
        }
        // On a screen too narrow for it all (a Rabbit r1's is some 213dp
        // to 320dp wide), the bar keeps the dot and the address and the
        // buttons their labels: the title and the icons go.
        int width = getResources().getConfiguration().screenWidthDp;
        boolean narrow = width < 340;
        if (titleView != null) titleView.setVisibility(narrow ? View.GONE : View.VISIBLE);
        int icons = width < 260 ? View.GONE : View.VISIBLE;
        findViewById(R.id.primaryIcon).setVisibility(icons);
        findViewById(R.id.toggleIcon).setVisibility(icons);
        // the dot says the state, in its colour; then the address
        View dot = findViewById(R.id.status_dot);
        if (dot != null) {
            android.graphics.drawable.GradientDrawable round = new android.graphics.drawable.GradientDrawable();
            round.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            round.setColor(ContextCompat.getColor(this, color));
            dot.setBackground(round);
            dot.setVisibility(word != 0 ? View.VISIBLE : View.GONE);
        }
        statusView.setText(address != null ? address : "");
        statusView.setVisibility(address != null ? View.VISIBLE : View.GONE);

        // the menu's header says the same, in full
        TextView drawerStatus = findViewById(R.id.drawer_status);
        if (drawerStatus != null) {
            android.text.SpannableStringBuilder full = new android.text.SpannableStringBuilder();
            if (word != 0) {
                full.append("\u25cf");
                full.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(this, color)),
                        0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                full.append("  ").append(getString(word));
            }
            if (address != null) {
                if (full.length() > 0) full.append("  \u00b7  ");
                full.append(address);
            }
            drawerStatus.setText(full);
        }
    }

    private void enable(View button, boolean enabled) {
        button.setEnabled(enabled);
        // neither the icon nor the button's own colour has a grey
        button.setAlpha(enabled ? 1.0f : 0.4f);
    }

    // The icon before the button's label; white on the coloured button,
    // which is the same in both themes.
    private void setIcon(int view, int icon, boolean white) {
        android.widget.ImageView image = findViewById(view);
        if (image == null || Integer.valueOf(icon).equals(image.getTag())) return;
        image.setTag(icon);
        android.graphics.drawable.Drawable d =
                androidx.appcompat.content.res.AppCompatResources.getDrawable(this, icon);
        if (d != null && white) {
            d = androidx.core.graphics.drawable.DrawableCompat.wrap(d.mutate());
            androidx.core.graphics.drawable.DrawableCompat.setTint(d, android.graphics.Color.WHITE);
        }
        image.setImageDrawable(d);
    }

    /**
     * The device's address in the bar follows the network: Android reports
     * every network that comes, goes or changes its addresses while the
     * screen is shown, and each look at the container reads the address
     * again, for a change nothing reports.
     */
    private android.net.ConnectivityManager.NetworkCallback addressWatch;

    private void watchAddress(boolean on) {
        android.net.ConnectivityManager cm =
                (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if (cm == null) return;
        try {
            if (addressWatch != null) {
                cm.unregisterNetworkCallback(addressWatch);
                addressWatch = null;
            }
            if (!on) return;
            addressWatch = new android.net.ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(android.net.Network network) {
                    readAddress();
                }

                @Override
                public void onLost(android.net.Network network) {
                    readAddress();
                }

                @Override
                public void onLinkPropertiesChanged(android.net.Network network,
                                                    android.net.LinkProperties properties) {
                    readAddress();
                }
            };
            cm.registerNetworkCallback(new android.net.NetworkRequest.Builder().build(), addressWatch);
        } catch (RuntimeException e) {
            // the looks still read it
            addressWatch = null;
        }
    }

    // From any thread; shown when it differs from the one in the bar.
    private void readAddress() {
        final String now = PrefStore.getLocalIpAddress(getApplicationContext());
        runOnUiThread(() -> {
            if (desktopGone || (now == null ? address == null : now.equals(address))) return;
            address = now;
            showButtons();
        });
    }

    // While the screen is shown, the look is taken every few seconds: the
    // container starts and stops while it is.
    private final android.os.Handler stateHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable stateLook = new Runnable() {
        @Override
        public void run() {
            updateDesktopItem();
            stateHandler.postDelayed(this, 3000);
        }
    };

    /**
     * Asks the app's root shell whether xrdp-sesman runs. It also notes
     * whether the container runs, and whether anything is at the
     * installation path (as installIfMissing() asks). A shell that does not answer (a prompt
     * for root that nobody takes) is ended, or no later look could start.
     */
    private boolean desktopIsUp() throws IOException {
        if (desktopGone) throw new IOException("the activity is gone");
        String target = PrefStore.getTargetPath(this);
        String answer = RootShell.run("d=down; c=down; case \"" + RootShell.names(PrefStore.getBinDir(this), "initd", "xrdp-sesman") + "\" in "
                        + "*xrdp-sesman*) d=up; c=up;; *initd*) c=up;; esac; "
                + "p=\"" + target.replace("\"", "\\\"") + "\"; case \"$p\" in \"\"|/*) ;; *) p=\"" + PrefStore.getEnvDir(this) + "/$p\" ;; esac; "
                + "if [ -z \"$p\" ] || [ -e \"$p\" ]; then i=present; else i=missing; fi; echo $d $c $i", 5000);
        if (answer == null) throw new IOException("no root");
        String[] words = answer.trim().split(" ");
        if (words.length != 3) throw new IOException("no answer");
        lookContainerUp = words[1].equals("up");
        lookInstalled = !words[2].equals("missing");
        return words[0].equals("up");
    }

    // What the last look said of the container; read by the thread that took it.
    private volatile boolean lookContainerUp = false;
    private volatile boolean lookInstalled = true;

    private void updateDesktopItem() {
        if (desktopCheck) return;
        desktopCheck = true;
        new Thread() {
            @Override
            public void run() {
                boolean up = false;
                boolean answered = false;
                final boolean changingBefore = com.desktopecho.trixie.ExecService.isChanging();
                readAddress();
                try {
                    up = desktopIsUp();
                    answered = true;
                } catch (Exception e) {
                    // No root shell: no desktop either.
                } finally {
                    desktopCheck = false;
                }
                final boolean enabled = up;
                final boolean known = answered;
                final boolean running = answered && lookContainerUp;
                final boolean present = !answered || lookInstalled;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        desktopUp = enabled;
                        containerKnown = known;
                        containerUp = running;
                        installed = present;
                        changingAtLook = changingBefore;
                        showButtons();
                    }
                });
            }
        }.start();
    }

    @Override
    protected void onDestroy() {
        desktopGone = true;
        com.desktopecho.trixie.HomeChooser.leave(this);
        stateHandler.removeCallbacks(stateLook);
        watchAddress(false);
        super.onDestroy();
    }

    private NetworkReceiver networkReceiver;
    private PowerReceiver powerReceiver;

    private NetworkReceiver getNetworkReceiver() {
        if (networkReceiver == null)
            networkReceiver = new NetworkReceiver();

        return networkReceiver;
    }

    private PowerReceiver getPowerReceiver() {
        if (powerReceiver == null)
            powerReceiver = new PowerReceiver();

        return powerReceiver;
    }

    /**
     * Show message in TextView, used from Logger
     *
     * @param log message
     */
    public static void showLog(final String log) {
        if (output == null || scroll == null) return;
        // show log in TextView
        output.post(() -> {
            output.setText(marked(output.getContext(), log));
            // scroll TextView to bottom
            scroll.post(() -> {
                scroll.fullScroll(View.FOCUS_DOWN);
                scroll.clearFocus();
            });
        });
    }

    // The console's marks in colour: what a step came to, and the lines that
    // open and close a command.
    private static final java.util.regex.Pattern MARKS = java.util.regex.Pattern.compile(
            "\\[(OK|SKIP|WARN|FAIL)\\]|^(?:>>>|<<<) .*$", java.util.regex.Pattern.MULTILINE);

    public static CharSequence marked(android.content.Context c, String log) {
        java.util.regex.Matcher m = MARKS.matcher(log);
        android.text.SpannableString text = null;
        while (m.find()) {
            if (text == null) text = new android.text.SpannableString(log);
            String kind = m.group(1);
            int color = kind == null ? R.color.logMark
                    : kind.equals("OK") ? R.color.logOk
                    : kind.equals("FAIL") ? R.color.logFail : R.color.logSkip;
            text.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(c, color)),
                    m.start(), m.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text == null ? log : text;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Check for ARM architecture
        String arch = System.getProperty("os.arch", "").toLowerCase();
        if (!(arch.contains("arm") || arch.contains("aarch64"))) {
            Toast.makeText(this, R.string.toast_device_unsupported, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        PrefStore.setLocale(this);
        setContentView(R.layout.activity_main);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            // The title, then the status at the bar's end.
            actionBar.setDisplayShowTitleEnabled(false);
            actionBar.setDisplayShowCustomEnabled(true);
            actionBar.setCustomView(R.layout.action_bar_main);
            View bar = actionBar.getCustomView();
            titleView = bar.findViewById(R.id.action_bar_title);
            statusView = bar.findViewById(R.id.status_text);
            titleView.setText(getTitle());
            if (bar.getParent() instanceof androidx.appcompat.widget.Toolbar) {
                androidx.appcompat.widget.Toolbar toolbar =
                        (androidx.appcompat.widget.Toolbar) bar.getParent();
                toolbar.setContentInsetStartWithNavigation(0);
                toolbar.setContentInsetsRelative(0, toolbar.getContentInsetEnd());
            }
        }

        drawer = findViewById(R.id.drawer_layout);
        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(
                this, drawer, R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        drawer.addDrawerListener(toggle);
        toggle.syncState();

        // The menu covers the screen but for a strip at its end. Upright it
        // is up to 440dp wide with two columns (under 340dp, one under the
        // other); on its side, up to 640dp with three: Device gets a column
        // of its own, between the app's and Maintenance.
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        boolean sideways = dm.widthPixels > dm.heightPixels && dm.widthPixels >= 600 * dm.density;
        View menu = findViewById(R.id.nav_view);
        menu.getLayoutParams().width = Math.min(dm.widthPixels - Math.round(32 * dm.density),
                Math.round((sideways ? 640 : 440) * dm.density));
        android.widget.LinearLayout columns = findViewById(R.id.drawer_columns);
        if (sideways) {
            android.widget.LinearLayout.LayoutParams between = new android.widget.LinearLayout.LayoutParams(
                    0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            between.setMarginStart(Math.round(16 * dm.density));
            columns.addView(drawerColumn(R.id.drawer_label_device, R.id.nav_android_settings), 1, between);
        } else if (dm.widthPixels < 340 * dm.density) {
            columns.setOrientation(android.widget.LinearLayout.VERTICAL);
            for (int column : new int[]{R.id.drawer_column_start, R.id.drawer_column_end}) {
                findViewById(column).setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        // The menu's rows (drawer_main)
        for (int row : new int[]{R.id.nav_settings, R.id.nav_properties,
                R.id.nav_android_settings, R.id.menu_install, R.id.menu_configure,
                R.id.menu_export, R.id.menu_status, R.id.nav_about, R.id.nav_exit}) {
            findViewById(row).setOnClickListener(v -> onDrawerItem(v.getId()));
        }
        ((TextView) findViewById(R.id.drawer_version)).setText(com.desktopecho.trixie.BuildConfig.VERSION_NAME);

        output = findViewById(R.id.outputView);
        scroll = findViewById(R.id.scrollView);

        output.setMovementMethod(LinkMovementMethod.getInstance());
        showButtons();

        // Network receiver
        if (PrefStore.isNetTrack(this)) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
            registerReceiver(getNetworkReceiver(), filter);
        } else if (networkReceiver != null) {
            unregisterReceiver(networkReceiver);
        }

        // Power receiver
        if (PrefStore.isPowerTrack(this)) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(getPowerReceiver(), filter);
        } else if (powerReceiver != null) {
            unregisterReceiver(powerReceiver);
        }

        waitForRoot();
        askForHome(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        askForHome(intent);
    }

    // Volume down was held as the app started, seen by its home screen or at
    // Android's boot (HomeChooser)
    private void askForHome(Intent intent) {
        if (intent == null || !intent.getBooleanExtra(com.desktopecho.trixie.HomeChooser.EXTRA, false)) return;
        // once, not again when the device turns
        intent.removeExtra(com.desktopecho.trixie.HomeChooser.EXTRA);
        hideStartSplash();
        com.desktopecho.trixie.HomeChooser.ask(this);
    }

    /**
     * Volume down held as this screen comes up: automatic start is turned
     * off, and the home screen asked for.
     */
    private void volumeHeld() {
        if (desktopGone || isFinishing() || com.desktopecho.trixie.HomeChooser.isAsking()) return;
        com.desktopecho.trixie.HomeChooser.turnOff(this);
        hideStartSplash();
        com.desktopecho.trixie.HomeChooser.ask(this);
    }

    // Whether the screen has had a press of volume down since it came up:
    // the repeats of one it has not had are of a button that was held before
    private boolean volumePressed;

    @Override
    protected void onStart() {
        super.onStart();
        volumePressed = false;
        // automatic start was turned off and the question has not been shown
        if (com.desktopecho.trixie.HomeChooser.isAsking()) com.desktopecho.trixie.HomeChooser.ask(this);
        // without root yet, waitForRoot looks once it is there, and the
        // repeats, where Android sends them to a new screen, say it before
        if (!rootConfirmed) return;
        new Thread(() -> {
            if (com.desktopecho.trixie.HomeChooser.held()) runOnUiThread(this::volumeHeld);
        }).start();
    }

    /**
     * What a start of the app does once it has root: the services, and the
     * operating environment when the app is newer than it.
     */
    private void startWithRoot() {
        if (EnvUtils.isLatestVersion(this)) {
            // battery protection, while the app runs (after an update, once
            // its files are new: UpdateEnvTask)
            com.desktopecho.trixie.Battery.start(this);
            // start services
            EnvUtils.execServices(getBaseContext(), new String[]{"telnetd"}, "start");
            installIfMissing();
        } else {
            // Update ENV
            updateEnvWithRequestPermissions();
        }
    }

    // Everything the app does needs root, so nothing is begun without it: at
    // its start the app asks its root shell who it is, again every two
    // seconds until the answer is root, and says so on the console each
    // time. Until then no touch and no key reaches the screen but Back,
    // which leaves the app. A root manager's question is another app's
    // window, and stays answerable. With root the console is cleared and
    // the start goes on. Once per run of the app: a screen made again, as
    // when the device turns, does not ask again.
    private static final long ROOT_CHECK_MS = 2000;
    private static volatile boolean rootConfirmed = false;
    // the console's lines while waiting, or null
    private StringBuilder rootWait;

    private void waitForRoot() {
        if (rootConfirmed) {
            startWithRoot();
            return;
        }
        rootWait = new StringBuilder();
        new Thread() {
            @Override
            public void run() {
                while (!desktopGone) {
                    runOnUiThread(() -> {
                        if (rootWait == null) return;
                        rootWait.append(getString(R.string.waiting_for_root)).append('\n');
                        // at once, not through showLog(), whose text would come
                        // after the console was cleared
                        output.setText(rootWait.toString());
                    });
                    // a refusal is not remembered here: every check asks
                    RootShell.retry();
                    // "id" alone: Android 5's id knows no -u and answers
                    // "uid=0(root) gid=0(root) ..." whatever it is asked.
                    String answer = RootShell.run("id", 5000);
                    if (answer != null && answer.trim().startsWith("uid=0(")) {
                        rootConfirmed = true;
                        // onStart could not look yet
                        final boolean held = com.desktopecho.trixie.HomeChooser.held();
                        runOnUiThread(() -> {
                            rootWait = null;
                            if (isFinishing() || desktopGone) return;
                            if (held) volumeHeld();
                            if (Logger.size() == 0) output.setText(R.string.help_text);
                            else Logger.show();
                            startWithRoot();
                        });
                        return;
                    }
                    try {
                        Thread.sleep(ROOT_CHECK_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }.start();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        return !rootConfirmed || super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent event) {
        return !rootConfirmed || super.dispatchGenericMotionEvent(event);
    }

    @Override
    public boolean dispatchTrackballEvent(android.view.MotionEvent event) {
        return !rootConfirmed || super.dispatchTrackballEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN && !volumePressed) {
            if (event.getRepeatCount() > 0) {
                volumeHeld();
                return true;
            }
            volumePressed = true;
        }
        if (!rootConfirmed && event.getKeyCode() != android.view.KeyEvent.KEYCODE_BACK) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void setTheme(int resId) {
        super.setTheme(PrefStore.getTheme(this));
    }

    // The bar's menu button opens and closes the menu at the screen's start,
    // which holds everything the app does: there is no menu at the bar's end.
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != android.R.id.home) return super.onOptionsItemSelected(item);
        if (drawer.isDrawerOpen(GravityCompat.START)) {
            drawer.closeDrawer(GravityCompat.START);
        } else {
            drawer.openDrawer(GravityCompat.START);
        }
        return true;
    }

    @Override
    public void onBackPressed() {
        if (drawer != null && drawer.isDrawerOpen(GravityCompat.START)) {
            drawer.closeDrawer(GravityCompat.START);
        } else {
            super.onBackPressed();
        }
    }

    // A new column of the menu, holding views taken out of the column they
    // were laid out in
    private android.widget.LinearLayout drawerColumn(int... views) {
        android.widget.LinearLayout column = new android.widget.LinearLayout(this);
        column.setOrientation(android.widget.LinearLayout.VERTICAL);
        for (int id : views) {
            View view = findViewById(id);
            ((android.view.ViewGroup) view.getParent()).removeView(view);
            column.addView(view);
        }
        return column;
    }

    private void onDrawerItem(int item) {
        switch (item) {
            case R.id.nav_properties:
                Intent intent_properties = new Intent(this, PropertiesActivity.class);
                startActivity(intent_properties);
                break;

            case R.id.nav_settings:
                Intent intent_settings = new Intent(this, SettingsActivity.class);
                startActivity(intent_settings);
                break;

            case R.id.nav_about:
                Intent intent_about = new Intent(this, AboutActivity.class);
                startActivity(intent_about);
                break;

            case R.id.nav_android_settings:
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (android.content.ActivityNotFoundException e) {
                    // a device without them
                }
                break;

            case R.id.menu_install:
                containerDeploy();
                break;

            case R.id.menu_configure:
                containerConfigure();
                break;

            case R.id.menu_export:
                containerExport();
                break;

            case R.id.menu_status:
                startActivity(new Intent(this, StatusActivity.class));
                break;

            case R.id.nav_exit:
                EnvUtils.execServices(getBaseContext(), new String[]{"telnetd"}, "stop");
                PrefStore.hideNotification(getBaseContext());
                finish();
                break;
        }

        drawer.closeDrawer(GravityCompat.START);
    }

    @Override
    public void onPause() {
        stateHandler.removeCallbacks(stateLook);
        watchAddress(false);
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // the desktop's client is over this screen now, with its own
        hideStartSplash();
    }

    @Override
    public void onResume() {
        super.onResume();

        // Root refused earlier is asked for again when the user comes back
        RootShell.retry();

        // the bar says the container's host name; the profile keeps its own
        // name (Profiles)
        // (shown with a capital first letter; the name itself is as it is)
        String host = PrefStore.getHostName(this);
        setTitle(host.isEmpty() ? host : host.substring(0, 1).toUpperCase(java.util.Locale.ROOT)
                + host.substring(1));

        // The buttons and the bar's status follow the container, and the
        // address the network, from now until the screen is left.
        watchAddress(true);
        stateHandler.removeCallbacks(stateLook);
        stateLook.run();

        // A spare desktop session, should none run: opening the desktop
        // then joins it instead of starting one
        com.desktopecho.trixie.DesktopClient.warm(this);

        // Keep running in the background, with the notification and the
        // wake and Wi-Fi locks of the settings
        PrefStore.showNotification(getBaseContext(), getIntent());

        // A start under way (at boot, or asked for elsewhere) is under the
        // tricerasplash here too
        if (com.desktopecho.trixie.ExecService.isStarting()) showStartSplash();

        // Restore font size
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, PrefStore.getFontSize(this));

        // Restore log
        if (rootWait != null) output.setText(rootWait.toString());
        else if (Logger.size() == 0) output.setText(R.string.help_text);
        else Logger.show();

        // Screen lock
        if (PrefStore.isScreenLock(this))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /**
     * Start container action, at once: a start changes nothing that a stop
     * does not undo.
     *
     * @param view
     */
    public void containerStart(View view) {
        // the console starts empty
        Logger.clear(this);
        output.setText("");
        EnvUtils.execService(getBaseContext(), "start", "-m");
        showStartSplash();
        showButtons();
    }

    /**
     * Stop container action
     *
     * @param view
     */
    public void containerStop(View view) {
        askThen(R.string.confirm_stop_title, R.plurals.confirm_stop_countdown,
                R.string.confirm_stop_now, this::stopNow);
    }

    /**
     * Restart container action: the Stop button held. Asked as a stop is.
     *
     * @param view
     */
    public void containerRestart(View view) {
        askThen(R.string.confirm_restart_title, R.plurals.confirm_restart_countdown,
                R.string.confirm_restart_now, this::restartNow);
    }

    private void restartNow() {
        // the console starts empty
        Logger.clear(this);
        output.setText("");
        EnvUtils.execService(getBaseContext(), "restart", "-m");
        showButtons();
    }

    private void askThen(int title, final int countdown, int now, final Runnable then) {
        // Asked with a countdown, as the desktop's menu asks before the
        // device restarts or powers off: the container stops when the
        // STOP_SECONDS have run out, or at once with the dialog's button. A
        // tap beside the dialog, or Back, cancels.
        final AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title)
                .setMessage(getResources().getQuantityString(countdown,
                        STOP_SECONDS, STOP_SECONDS))
                .setIcon(R.drawable.ic_warning_24dp)
                .setCancelable(true)
                .setPositiveButton(now, null)
                .create();
        dialog.setCanceledOnTouchOutside(true);
        final android.os.CountDownTimer timer = new android.os.CountDownTimer(STOP_SECONDS * 1000L, 250) {
            @Override
            public void onTick(long left) {
                int seconds = (int) ((left + 999) / 1000);
                dialog.setMessage(getResources().getQuantityString(countdown,
                        seconds, seconds));
            }

            @Override
            public void onFinish() {
                if (!dialog.isShowing()) return;
                dialog.dismiss();
                then.run();
            }
        };
        dialog.setOnDismissListener(d -> timer.cancel());
        dialog.setButton(AlertDialog.BUTTON_POSITIVE, getString(now), (d, id) -> {
            timer.cancel();
            then.run();
        });
        dialog.show();
        // a wide button: it is the one thing to press here
        android.widget.Button go = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (go != null) {
            int wide = Math.round(220 * getResources().getDisplayMetrics().density);
            go.setMinWidth(wide);
            go.setMinimumWidth(wide);
        }
        timer.start();
    }

    private static final int STOP_SECONDS = 30;

    private void stopNow() {
        // the console starts empty
        Logger.clear(this);
        output.setText("");
        EnvUtils.execService(getBaseContext(), "stop", "-u");
        showButtons();
    }

    /**
     * When the app is ready and nothing is installed at the installation
     * path yet, ask to install, as Install in the menu does. The path can
     * be one only root can see, so a root shell looks; without root nothing
     * is asked.
     */
    public void installIfMissing() {
        final String target = PrefStore.getTargetPath(this);
        final String envDir = PrefStore.getEnvDir(this);
        new Thread() {
            @Override
            public void run() {
                String answer = RootShell.run("p=\"" + target.replace("\"", "\\\"") + "\"; case \"$p\" in \"\"|/*) ;; *) p=\"" + envDir + "/$p\" ;; esac; "
                        + "if [ -z \"$p\" ] || [ -e \"$p\" ]; then echo present; else echo missing; fi", 10000);
                if (answer != null && answer.trim().equals("missing")) {
                    runOnUiThread(() -> {
                        if (!isFinishing()) containerDeploy();
                    });
                }
            }
        }.start();
    }

    /**
     * A deploy starts on an empty console: what it prints is all there is.
     */
    private void clearForDeploy() {
        Logger.clear(this);
        output.setText("");
    }

    /**
     * Container deploy action
     */
    private void containerDeploy() {
        float density = getResources().getDisplayMetrics().density;
        // Trixie Launcher: the app becomes Android's home screen and the
        // desktop opens at every boot (App settings' Automatic
        // start, with Trixie.apk Launcher).
        final CheckBox launcher = new CheckBox(this);
        launcher.setText(R.string.launcher_title);
        launcher.setChecked(PrefStore.isTrixieLauncher(this));
        launcher.setPaddingRelative((int) (12 * density), launcher.getPaddingTop(),
                launcher.getPaddingEnd(), launcher.getPaddingBottom());
        android.widget.LinearLayout boxes = new android.widget.LinearLayout(this);
        boxes.setOrientation(android.widget.LinearLayout.VERTICAL);
        boxes.addView(launcher);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(this);
        // in line with the dialog's message
        frame.setPadding((int) (20 * density), (int) (8 * density), (int) (20 * density), 0);
        frame.addView(boxes);
        AlertDialog install = new AlertDialog.Builder(this)
                .setTitle(R.string.title_install_dialog)
                .setMessage(R.string.message_install_dialog)
                .setView(frame)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> {
                            if (PrefStore.isTrixieLauncher(this) != launcher.isChecked())
                                com.desktopecho.trixie.TrixieLauncher.setAutostart(this, launcher.isChecked(),
                                        launcher.isChecked() ? PrefStore.AUTOSTART_LAUNCHER : PrefStore.AUTOSTART_SERVER,
                                        PrefStore.getAutostartDelay(this));
                            clearForDeploy();
                            EnvUtils.execService(getApplicationContext(), "deploy", null);
                            showButtons();
                        })
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
        // The checkbox half as far below the message: the space is the
        // frame's own and what the message's panel keeps below a short
        // message, as it is at least 48dp high.
        View content = install.findViewById(androidx.appcompat.R.id.contentPanel);
        View message = install.findViewById(androidx.appcompat.R.id.scrollView);
        if (content != null && message != null) {
            content.post(() -> {
                int below = content.getHeight() - message.getBottom();
                if (below < 0) return;
                content.setMinimumHeight(0);
                frame.setPadding(frame.getPaddingLeft(), (below + frame.getPaddingTop()) / 2,
                        frame.getPaddingRight(), 0);
            });
        }
    }

    /**
     * Container configure action
     */
    private void containerConfigure() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_configure_dialog)
                .setMessage(R.string.message_configure_dialog)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> {
                            clearForDeploy();
                            EnvUtils.execService(getBaseContext(), "deploy", "-m -n bootstrap");
                        })
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
    }

    /**
     * Container export action
     */
    private void containerExport() {
        // A 32-bit Debian userspace exports as trixie32.tar.gz, a 64-bit one
        // as trixie.tar.gz, the names of the release's images. Each start
        // records which the container is (deploy.sh); only root can read
        // that file. Before the first start, the device's architecture says.
        final String envDir = PrefStore.getEnvDir(this);
        new Thread() {
            @Override
            public void run() {
                String answer = RootShell.run("cat \"" + envDir + "/userspace\" 2>/dev/null", 5000);
                String userspace = answer == null ? "" : answer.trim();
                final boolean arm32 = userspace.equals("armv7")
                        || (!userspace.equals("arm64") && PrefStore.getArch().equals("arm"));
                // The archive goes to the Documents folder; where root cannot
                // write there (no shared storage, or one closed to root), to
                // /data/local/tmp.
                String probe = RootShell.run("d=/sdcard/Documents; mkdir -p $d 2>/dev/null;"
                        + " f=$d/.trixie-export; : 2>/dev/null >$f && rm -f $f && echo ok", 10000);
                final String folder = probe != null && probe.trim().equals("ok")
                        ? "/sdcard/Documents/" : "/data/local/tmp/";
                runOnUiThread(() -> {
                    if (!isFinishing()) showExportDialog(arm32, folder);
                });
            }
        }.start();
    }

    private void showExportDialog(boolean arm32, String folder) {
        final EditText input = new EditText(this);
        input.setText(folder + getString(arm32 ? R.string.rootfs_archive32 : R.string.rootfs_archive));
        input.setSingleLine(true);
        // a field with a frame, like the console's, and the console's face
        input.setBackgroundResource(R.drawable.console_frame);
        input.setTypeface(android.graphics.Typeface.MONOSPACE);
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14);
        int in = Math.round(12 * getResources().getDisplayMetrics().density);
        input.setPadding(in, in, in, in);
        // in line with the dialog's text, and clear of it and of the buttons
        float d = getResources().getDisplayMetrics().density;
        android.widget.FrameLayout line = new android.widget.FrameLayout(this);
        line.setPadding(Math.round(20 * d), Math.round(12 * d), Math.round(20 * d), Math.round(8 * d));
        line.addView(input);
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_export_dialog)
                .setMessage(arm32 ? R.string.message_export_dialog32 : R.string.message_export_dialog)
                .setCancelable(false)
                .setView(line)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> EnvUtils.execService(getBaseContext(), "export", input.getText().toString()))
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
    }

    private void updateEnvWithRequestPermissions() {
        boolean hasPermission = (ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED);
        if (hasPermission) {
            new UpdateEnvTask(this).execute();
            return;
        }
        // The app needs root anyway, so root grants the permission and the
        // user is not asked for it. Without root, the user is asked.
        final String pkg = getPackageName();
        new Thread() {
            @Override
            public void run() {
                RootShell.run("pm grant " + pkg + " android.permission.READ_EXTERNAL_STORAGE; "
                        + "pm grant " + pkg + " android.permission.WRITE_EXTERNAL_STORAGE", 30000);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (ContextCompat.checkSelfPermission(MainActivity.this,
                            Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                        new UpdateEnvTask(MainActivity.this).execute();
                    } else {
                        ActivityCompat.requestPermissions(MainActivity.this,
                                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_WRITE_STORAGE);
                    }
                });
            }
        }.start();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_WRITE_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                new UpdateEnvTask(this).execute();
            } else {
                Toast.makeText(this, getString(R.string.write_permissions_disallow), Toast.LENGTH_LONG).show();
            }
        }
    }
}
