package com.desktopecho.trixie.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;

import com.desktopecho.trixie.DesktopClient;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.RootShell;

/**
 * Android's home screen (TrixieLauncher, the alias ".HomeLauncher"), when
 * automatic start's Trixie.apk Launcher made the app the default home app or the user
 * picked it in Android. The home screen is the desktop: this shows
 * nothing of its own but the tricerasplash (the blue triceratops on black)
 * until the desktop is in front, and Home
 * is the desktop's Whisker menu.
 *
 * At boot it starts the container, whose start hook opens the desktop as
 * soon as xrdp takes its connection; when the desktop's session runs already, it opens the desktop
 * at once. Home, with the desktop open, brings it back with its Whisker menu
 * opened, or closed if it was open (SessionActivity.menuInFront).
 *
 * The desktop left (Back, or "Back to Trixie.apk" in its menu): Trixie.apk's
 * own screen shows, where the desktop opens again and the launcher can be
 * turned off in App settings. Without root that screen shows too.
 *
 * Volume down held while the tricerasplash shows turns automatic start off
 * and asks for another home screen (HomeChooser).
 */
public class HomeActivity extends Activity {

    private volatile boolean gone;
    // The desktop is being opened or brought to the front from here
    private boolean opening;
    // The tricerasplash: black alone while Home only brings the open
    // desktop back, which would flash the triceratops
    private com.freerdp.freerdpcore.presentation.Tricerasplash splash;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The tricerasplash, as the desktop's client shows it while it
        // connects (session.xml): the triceratops is in front from boot
        // until the desktop has appeared.
        splash = new com.freerdp.freerdpcore.presentation.Tricerasplash(this);
        setContentView(splash);
        // A new home screen: at boot, or Android made it again
        if (savedInstanceState == null && !com.desktopecho.trixie.HomeChooser.isAsking())
            openDesktop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
        // Home pressed. With the desktop open, it comes back to the front with
        // its menu opened (or closed, if it was open), as the toolbar's button
        // does. Otherwise the desktop opens.
        if (com.freerdp.freerdpcore.presentation.SessionActivity.menuInFront(this)) {
            opening = true;
            splash.setContentShown(false);
            overridePendingTransition(0, 0);
            return;
        }
        openDesktop();
    }

    // Back here with nothing on its way: the desktop was left, and the app's
    // own screen shows. Not at once: as the desktop opens, the activity that
    // starts its client is over this one for a moment and gone again
    // (DesktopActivity), and the app's screen showed between the two
    // tricerasplashes. So it waits LEFT_MS, and for the client not to be open.
    private static final long LEFT_MS = 1500;
    private boolean resumed;
    private final Runnable left = new Runnable() {
        @Override
        public void run() {
            if (!resumed || gone || opening
                    || com.freerdp.freerdpcore.presentation.SessionActivity.isOpen())
                return;
            // the client is on its way, or the container is starting and
            // will open it: looked at again
            if (DesktopClient.isOpening() || com.desktopecho.trixie.ExecService.isStarting()
                    || com.desktopecho.trixie.ExecService.isChanging())
                splash.postDelayed(this, LEFT_MS);
            else
                showApp();
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        bars();
        splash.removeCallbacks(left);
        if (!opening) splash.postDelayed(left, LEFT_MS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        splash.removeCallbacks(left);
        opening = false;
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) bars();
    }

    // Android's bars are hidden, as the desktop's client hides them: the
    // screen is black but for the tricerasplash.
    private void bars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    protected void onDestroy() {
        gone = true;
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Back on a home screen goes nowhere
    }

    /** Trixie.apk's own screen. */
    private void showApp() {
        if (gone) return;
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        // a key held repeats
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() > 0) {
            volumeHeld();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void volumeHeld() {
        if (gone) return;
        gone = true;
        com.desktopecho.trixie.HomeChooser.turnOffAndAsk(this);
        finish();
    }

    private static final long ROOT_WAIT_MS = 60000;
    private static final long ROOT_AGAIN_MS = 2000;

    private void openDesktop() {
        splash.setContentShown(true);
        opening = true;
        // Home is the desktop's menu, also when the desktop has to be opened first
        com.freerdp.freerdpcore.presentation.SessionActivity.menuWhenOpened();
        new Thread(() -> {
            // what runs: the desktop's session (xrdp-sesman), the container (initd)
            String answer = null;
            // Without root the look is taken again for ROOT_WAIT_MS, under the
            // tricerasplash: as Android starts, a root manager may give no
            // root yet (SuperSU gives none until Android has started), and
            // the app's own screen showed in the tricerasplash's place.
            long until = android.os.SystemClock.elapsedRealtime() + ROOT_WAIT_MS;
            while (!gone) {
                answer = RootShell.run("d=down; c=down; case \"" + RootShell.names(PrefStore.getBinDir(this), "initd", "xrdp-sesman") + "\" in "
                        + "*xrdp-sesman*) d=up; c=up;; *initd*) c=up;; esac; "
                        + EnvUtils.lookAtInstall(this) + "echo $i $d $c", 5000);
                if (answer != null || android.os.SystemClock.elapsedRealtime() >= until) break;
                try {
                    Thread.sleep(ROOT_AGAIN_MS);
                } catch (InterruptedException e) {
                    return;
                }
                RootShell.retry();
            }
            if (gone) return;
            if (answer == null) {
                runOnUiThread(this::showApp);
                return;
            }
            if (com.desktopecho.trixie.HomeChooser.held()) {
                runOnUiThread(this::volumeHeld);
                return;
            }
            // the key's repeats may have said so meanwhile
            if (gone) return;
            answer = answer.trim();
            if (!answer.startsWith("present ")) {
                // no whole container to start: the app's screen has Install,
                // or shows how far the install is
                runOnUiThread(this::showApp);
            } else if (answer.startsWith("present up")) {
                runOnUiThread(() -> DesktopClient.start(HomeActivity.this));
            } else if (!answer.endsWith(" up")) {
                // not running: its start opens the desktop
                EnvUtils.execService(getApplicationContext(), "start", "-m");
            }
            // else the container is starting, and will open the desktop
        }).start();
    }
}
