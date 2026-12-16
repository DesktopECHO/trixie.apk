package com.desktopecho.trixie.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.desktopecho.trixie.Battery;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.TrixieLauncher;

/**
 * The app was updated: its operating environment (cli.sh, the container's
 * scripts) is this version's at once, and battery protection runs this
 * version's script, without waiting for the app to be opened. It is the home
 * screen still, where Android forgot that (TrixieLauncher). The running
 * container takes its new files at its next start.
 */
public class UpdateReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        // in ExecService, which updates the environment before any command:
        // an update can take longer than a broadcast may
        EnvUtils.execService(context, "update", null);
        Battery.update(context);
        // kept running until it is done
        PendingResult wait = goAsync();
        TrixieLauncher.updated(context, wait::finish);
    }
}
