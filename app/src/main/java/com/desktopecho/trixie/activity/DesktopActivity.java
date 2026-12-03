package com.desktopecho.trixie.activity;

import android.app.Activity;
import android.os.Bundle;

import com.desktopecho.trixie.DesktopClient;

/**
 * Opens the desktop and goes. The container's start hook starts it
 * (am start -n com.desktopecho.trixie/.activity.DesktopActivity), as the
 * session needs an activity to start from.
 */
public class DesktopActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DesktopClient.start(this);
        finish();
    }
}
