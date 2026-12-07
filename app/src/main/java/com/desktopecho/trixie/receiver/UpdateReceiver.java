package com.desktopecho.trixie.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.desktopecho.trixie.Battery;

/**
 * The app was updated: battery protection runs this version's script from
 * now on, without waiting for the app to be opened.
 */
public class UpdateReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))
            Battery.update(context);
    }
}
