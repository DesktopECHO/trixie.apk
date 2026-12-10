package com.desktopecho.trixie.activity;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import com.desktopecho.trixie.PrefStore;
import com.freerdp.freerdpcore.presentation.Tricerasplash;

/**
 * The screen while the device powers off or restarts from the desktop
 * (ActionReceiver, "power"): the tricerasplash, the triceratops with the
 * console under it from its first line, as the container stops service by
 * service, until Android goes down. Nothing closes it: Back does nothing.
 */
public class PowerActivity extends Activity {

    /** Opens it over the desktop, with no opening animation. */
    public static void show(Context c) {
        Intent intent = new Intent(c, PowerActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        c.startActivity(intent,
                android.app.ActivityOptions.makeCustomAnimation(c, 0, 0).toBundle());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Tricerasplash.setConsoleSize(PrefStore.getFontSize(this));
        setContentView(new Tricerasplash(this));
        Tricerasplash.showWholeConsole();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Android's bars hidden, as under the other splashes
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public void onBackPressed() {
        // the device is going down
    }
}
