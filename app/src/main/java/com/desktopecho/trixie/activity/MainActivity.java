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
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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

import com.google.android.material.navigation.NavigationView;

import com.desktopecho.trixie.DesktopClient;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.Logger;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.R;
import com.desktopecho.trixie.RootShell;
import com.desktopecho.trixie.UpdateEnvTask;
import com.desktopecho.trixie.receiver.NetworkReceiver;
import com.desktopecho.trixie.receiver.PowerReceiver;

public class MainActivity extends AppCompatActivity implements
        NavigationView.OnNavigationItemSelectedListener {

    private static final int REQUEST_WRITE_STORAGE = 112;
    private static TextView output;
    private static ScrollView scroll;

    private DrawerLayout drawer;

    // "Desktop" in the menu, and whether a look at xrdp-sesman is under way.
    private MenuItem desktopItem;
    private volatile boolean desktopCheck = false;

    /**
     * "Desktop" in the menu can be chosen only while the container's
     * xrdp-sesman runs, as there is no desktop to open without it. The
     * process is root's, which the app itself cannot see, so a root shell
     * looks through /proc; that works on every Android, with no tool that
     * some lack. The answer comes a moment later, from another thread.
     */
    private void showDesktopItem(final boolean enabled) {
        if (desktopItem == null) return;
        desktopItem.setEnabled(enabled);
        // The row that shows the item does not always take the new state
        // over by itself (it kept the grey of an item that became active),
        // so give it to the row and to what is in it, once the menu has
        // drawn the change.
        final View menu = findViewById(R.id.nav_view);
        if (menu == null) return;
        menu.post(new Runnable() {
            @Override
            public void run() {
                setEnabledDeep(menu.findViewById(R.id.nav_terminal), enabled);
            }
        });
    }

    private static void setEnabledDeep(View view, boolean enabled) {
        if (view == null) return;
        // The checkbox beside it can be changed while there is no desktop.
        if (view.getId() == R.id.desktop_autostart) return;
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setEnabledDeep(group.getChildAt(i), enabled);
            }
        }
        view.refreshDrawableState();
    }

    /**
     * The menu's colours have none for an item that cannot be chosen, so such
     * an item looks like the others. Give the names and the icons a grey for
     * that state; the menu then draws it from the item's own state.
     */
    private static ColorStateList withDisabledGrey(ColorStateList colors) {
        int normal = colors != null ? colors.getDefaultColor() : Color.WHITE;
        return new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{Color.GRAY, normal});
    }

    private volatile boolean desktopGone = false;

    /**
     * START can be pressed only while the container does not run, and STOP
     * only while it does: the one that would do nothing is grey. The
     * container runs while its init (initd) or its xrdp-sesman does, which
     * the look for the desktop reports as well. While that is not known (no
     * answer yet, or no root), both can be pressed. A button just pressed
     * stays grey for a while: starting and stopping take time, and the
     * container's init is not there from the first moment.
     */
    private boolean containerKnown = false;
    private boolean containerUp = false;
    private static final long PRESSED_MS = 20000;
    private long startPressed = -PRESSED_MS;
    private long stopPressed = -PRESSED_MS;

    private void showButtons() {
        long now = android.os.SystemClock.elapsedRealtime();
        boolean start = !(containerKnown && containerUp) && now - startPressed > PRESSED_MS;
        boolean stop = !(containerKnown && !containerUp) && now - stopPressed > PRESSED_MS;
        showButton(R.id.startButton, start);
        showButton(R.id.stopButton, stop);
    }

    private void showButton(int id, boolean enabled) {
        View button = findViewById(id);
        if (button == null) return;
        button.setEnabled(enabled);
        // the icon has no grey of its own
        button.setAlpha(enabled ? 1.0f : 0.4f);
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
     * whether the container runs. A shell that does not answer (a prompt
     * for root that nobody takes) is ended, or no later look could start.
     */
    private boolean desktopIsUp() throws IOException {
        if (desktopGone) throw new IOException("the activity is gone");
        String answer = RootShell.run("d=down; c=down; for f in /proc/[0-9]*/comm; do read n < $f || continue; case \"$n\" in xrdp-sesman) d=up; c=up; break;; initd) c=up;; esac; done 2>/dev/null; echo $d $c", 5000);
        if (answer == null) throw new IOException("no root");
        answer = answer.trim();
        lookContainerUp = answer.endsWith(" up");
        return answer.startsWith("up");
    }

    // What the last look said of the container; read by the thread that took it.
    private volatile boolean lookContainerUp = false;

    private void updateDesktopItem() {
        if (desktopCheck) return;
        desktopCheck = true;
        new Thread() {
            @Override
            public void run() {
                boolean up = false;
                boolean answered = false;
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
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showDesktopItem(enabled);
                        containerKnown = known;
                        containerUp = running;
                        showButtons();
                    }
                });
            }
        }.start();
    }

    @Override
    protected void onDestroy() {
        desktopGone = true;
        stateHandler.removeCallbacks(stateLook);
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
            output.setText(log);
            // scroll TextView to bottom
            scroll.post(() -> {
                scroll.fullScroll(View.FOCUS_DOWN);
                scroll.clearFocus();
            });
        });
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
        }

        drawer = findViewById(R.id.drawer_layout);
        ActionBarDrawerToggle toggle = new ActionBarDrawerToggle(
                this, drawer, R.string.navigation_drawer_open, R.string.navigation_drawer_close);
        drawer.addDrawerListener(toggle);
        toggle.syncState();

        NavigationView navigationView = findViewById(R.id.nav_view);
        navigationView.setNavigationItemSelectedListener(this);

        // "Desktop" starts inactive, and is looked at again whenever the
        // menu starts to open.
        desktopItem = navigationView.getMenu().findItem(R.id.nav_terminal);
        navigationView.setItemTextColor(withDisabledGrey(navigationView.getItemTextColor()));
        navigationView.setItemIconTintList(withDisabledGrey(navigationView.getItemIconTintList()));
        showDesktopItem(false);

        // The checkbox beside "Desktop": whether a start of the container
        // opens the desktop.
        View autostart = desktopItem.getActionView();
        if (autostart instanceof CheckBox) {
            CheckBox box = (CheckBox) autostart;
            box.setChecked(PrefStore.isDesktopAutostart(this));
            box.setOnCheckedChangeListener((b, checked) ->
                    PrefStore.setDesktopAutostart(MainActivity.this, checked));
            // The menu puts it in a frame at the top of the row, with the
            // frame's default place in it (its layout_gravity is lost, as the
            // menu inflates it without a parent): put both in the middle of
            // the row's height.
            box.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    if (!(v.getParent() instanceof View)) return;
                    View frame = (View) v.getParent();
                    ViewGroup.LayoutParams own = v.getLayoutParams();
                    if (own instanceof FrameLayout.LayoutParams &&
                            ((FrameLayout.LayoutParams) own).gravity != Gravity.CENTER_VERTICAL) {
                        ((FrameLayout.LayoutParams) own).gravity = Gravity.CENTER_VERTICAL;
                        v.setLayoutParams(own);
                    }
                    ViewGroup.LayoutParams lp = frame.getLayoutParams();
                    if (lp instanceof LinearLayout.LayoutParams &&
                            ((LinearLayout.LayoutParams) lp).gravity != Gravity.CENTER_VERTICAL) {
                        ((LinearLayout.LayoutParams) lp).gravity = Gravity.CENTER_VERTICAL;
                        frame.setLayoutParams(lp);
                    }
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                }
            });
        }
        drawer.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerStateChanged(int newState) {
                if (newState != DrawerLayout.STATE_IDLE) updateDesktopItem();
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                updateDesktopItem();
            }
        });

        output = findViewById(R.id.outputView);
        scroll = findViewById(R.id.scrollView);

        output.setMovementMethod(LinkMovementMethod.getInstance());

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

        if (EnvUtils.isLatestVersion(this)) {
            // start services
            EnvUtils.execServices(getBaseContext(), new String[]{"telnetd", "httpd"}, "start");
            installIfMissing();
        } else {
            // Update ENV
            updateEnvWithRequestPermissions();
        }
    }

    @Override
    public void setTheme(int resId) {
        super.setTheme(PrefStore.getTheme(this));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        PrefStore.setLocale(this);
        getMenuInflater().inflate(R.menu.activity_main_portrait, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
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
                containerStatus();
                break;
            case R.id.menu_clear:
                clearLog();
                break;
            case android.R.id.home:
                if (drawer.isDrawerOpen(GravityCompat.START)) {
                    drawer.closeDrawer(GravityCompat.START);
                } else {
                    drawer.openDrawer(GravityCompat.START);
                }
                break;
            default:
                return super.onOptionsItemSelected(item);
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

    @Override
    public boolean onNavigationItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case R.id.nav_profiles:
                Intent intent_profiles = new Intent(this, ProfilesActivity.class);
                startActivity(intent_profiles);
                break;

            case R.id.nav_properties:
                Intent intent_properties = new Intent(this, PropertiesActivity.class);
                startActivity(intent_properties);
                break;

            case R.id.nav_terminal:
                DesktopClient.start(this);
                break;

            case R.id.nav_settings:
                Intent intent_settings = new Intent(this, SettingsActivity.class);
                startActivity(intent_settings);
                break;

            case R.id.nav_about:
                Intent intent_about = new Intent(this, AboutActivity.class);
                startActivity(intent_about);
                break;

            case R.id.nav_exit:
                EnvUtils.execServices(getBaseContext(), new String[]{"telnetd", "httpd"}, "stop");
                PrefStore.hideNotification(getBaseContext());
                finish();
                break;
        }

        drawer.closeDrawer(GravityCompat.START);
        return true;
    }

    @Override
    public void onPause() {
        stateHandler.removeCallbacks(stateLook);
        super.onPause();
    }

    @Override
    public void onResume() {
        super.onResume();

        // Root refused earlier is asked for again when the user comes back
        RootShell.retry();

        String profileName = PrefStore.getProfileName(this);
        String ipAddress = PrefStore.getLocalIpAddress();
        setTitle(profileName + "  •  " + ipAddress);

        // The desktop item and the START and STOP buttons follow the
        // container, from now until the screen is left.
        stateHandler.removeCallbacks(stateLook);
        stateLook.run();

        // Keep running in the background, with the notification and the
        // wake and Wi-Fi locks of the settings
        PrefStore.showNotification(getBaseContext(), getIntent());

        // Restore font size
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, PrefStore.getFontSize(this));

        // Restore log
        if (Logger.size() == 0) output.setText(R.string.help_text);
        else Logger.show();

        // Screen lock
        if (PrefStore.isScreenLock(this))
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    /**
     * Clear logs
     */
    private void clearLog() {
        Logger.clear(this);
        output.setText(R.string.help_text);
    }

    /**
     * Start container action, at once: a start changes nothing that a stop
     * does not undo.
     *
     * @param view
     */
    public void containerStart(View view) {
        EnvUtils.execService(getBaseContext(), "start", "-m");
        startPressed = android.os.SystemClock.elapsedRealtime();
        showButtons();
    }

    /**
     * Stop container action
     *
     * @param view
     */
    public void containerStop(View view) {
        new AlertDialog.Builder(this).setTitle(R.string.confirm_stop_title)
                .setMessage(R.string.confirm_stop_message)
                .setIcon(android.R.drawable.ic_dialog_alert)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> {
                            EnvUtils.execService(getBaseContext(), "stop", "-u");
                            stopPressed = android.os.SystemClock.elapsedRealtime();
                            showButtons();
                        })
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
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
     * Container deploy action
     */
    private void containerDeploy() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_install_dialog)
                .setMessage(R.string.message_install_dialog)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> EnvUtils.execService(getApplicationContext(), "deploy", null))
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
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
                        (dialog, id) -> EnvUtils.execService(getBaseContext(), "deploy", "-m -n bootstrap"))
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
    }

    /**
     * Container export action
     */
    private void containerExport() {
        final EditText input = new EditText(this);
        final String rootfsArchive = getString(R.string.rootfs_archive);
        input.setText(rootfsArchive);
        new AlertDialog.Builder(this)
                .setTitle(R.string.title_export_dialog)
                .setCancelable(false)
                .setView(input)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> EnvUtils.execService(getBaseContext(), "export", input.getText().toString()))
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel())
                .show();
    }

    /**
     * Container status action
     */
    private void containerStatus() {
        EnvUtils.execService(getBaseContext(), "status", null);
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
