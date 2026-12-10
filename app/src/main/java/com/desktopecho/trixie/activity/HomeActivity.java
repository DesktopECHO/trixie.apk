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
 * Android's home screen while Trixie Launcher is on (TrixieLauncher, the
 * alias ".HomeLauncher"). The home screen is the desktop: this shows
 * nothing of its own, only black, until the desktop is in front, and Home
 * is the desktop's Whisker menu.
 *
 * At boot it starts the container, whose start hook opens the desktop as
 * soon as xrdp takes its connection (Desktop autostart, which the launcher
 * keeps on); when the desktop's session runs already, it opens the desktop
 * at once. Home, with the desktop open, brings it back with its Whisker menu
 * opened, or closed if it was open (SessionActivity.menuInFront).
 *
 * The desktop left (Back, or "Back to Trixie.apk" in its menu): Trixie.apk's
 * own screen shows, where the desktop opens again and the launcher can be
 * turned off in App settings. Without root, or with the launcher turned off
 * while Android still has this as its home, that screen shows too.
 */
public class HomeActivity extends Activity {

    private volatile boolean gone;
    // The desktop is being opened or brought to the front from here
    private boolean opening;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        View black = new View(this);
        black.setBackgroundColor(Color.BLACK);
        setContentView(black);
        // A new home screen: at boot, or Android made it again
        if (savedInstanceState == null)
            openDesktop();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null || !intent.hasCategory(Intent.CATEGORY_HOME)) return;
        // Home pressed. With the desktop open, it comes back to the front with
        // its menu opened (or closed, if it was open), as the toolbar's button
        // does. Otherwise the desktop opens.
        if (PrefStore.isTrixieLauncher(this)
                && com.freerdp.freerdpcore.presentation.SessionActivity.menuInFront(this)) {
            opening = true;
            overridePendingTransition(0, 0);
            return;
        }
        openDesktop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // back here with nothing on its way: the desktop was left
        if (!opening) showApp();
    }

    @Override
    protected void onPause() {
        super.onPause();
        opening = false;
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

    private void openDesktop() {
        if (!PrefStore.isTrixieLauncher(this)) {
            showApp();
            return;
        }
        opening = true;
        new Thread(() -> {
            // what runs: the desktop's session (xrdp-sesman), the container (initd)
            String answer = RootShell.run("d=down; c=down; for f in /proc/[0-9]*/comm; do read n < $f || continue; "
                    + "case \"$n\" in xrdp-sesman) d=up; c=up; break;; initd) c=up;; esac; done 2>/dev/null; echo $d $c", 5000);
            if (gone) return;
            if (answer == null) {
                runOnUiThread(this::showApp);
                return;
            }
            answer = answer.trim();
            if (answer.startsWith("up")) {
                runOnUiThread(() -> DesktopClient.start(HomeActivity.this));
            } else if (!answer.endsWith(" up")) {
                // not running: its start opens the desktop
                if (!PrefStore.isDesktopAutostart(this))
                    PrefStore.setDesktopAutostart(this, true);
                EnvUtils.execService(getApplicationContext(), "start", "-m");
            }
            // else the container is starting, and will open the desktop
        }).start();
    }
}
