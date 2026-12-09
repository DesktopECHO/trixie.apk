package com.desktopecho.trixie;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;

/**
 * The app's own files (its scripts and tools) unpacked anew, with a panel
 * that says so until it is done. The panel cannot be dismissed: not by Back,
 * nor by a touch outside it. On the main screen it covers the console
 * exactly; elsewhere it is a panel in the middle of the screen. It appears in
 * place, without animation, once the screen under it is drawn. An update
 * that is not done after 60 seconds is given up: the panel goes and the
 * error is said.
 */
public class UpdateEnvTask extends AsyncTask<String, Void, Boolean> {

    private static final long TIMEOUT_MS = 60000;

    private Dialog dialog;
    private final WeakReference<Context> contextWeakReference;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::timedOut;

    private void timedOut() {
        if (getStatus() == Status.FINISHED) return;
        cancel(true);
        close();
        Context context = contextWeakReference.get();
        if (context != null)
            Toast.makeText(context, R.string.toast_updating_env_error, Toast.LENGTH_SHORT).show();
    }

    public UpdateEnvTask(Context c) {
        contextWeakReference = new WeakReference<>(c);
    }

    @Override
    protected void onPreExecute() {
        Context context = contextWeakReference.get();
        if (context == null) return;
        dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_working);
        ((TextView) dialog.findViewById(R.id.working_text)).setText(R.string.updating_env_message);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(0));
            // it is there at once: no fade, no slide
            window.setWindowAnimations(0);
        }
        // Over the console, where there is one, and only once the screen
        // under it has been laid out and drawn: the panel is placed before
        // it is shown, so it never moves, and it comes after the main
        // screen, not before it.
        final View console = context instanceof Activity
                ? ((Activity) context).findViewById(R.id.scrollView) : null;
        if (console == null) {
            dialog.show();
        } else {
            console.post(() -> open(console, 20));
        }
        handler.postDelayed(timeout, TIMEOUT_MS);
    }

    // Shows the panel over the console; a console not laid out yet is waited
    // for, a few frames at most.
    private void open(View console, int tries) {
        if (dialog == null || getStatus() == Status.FINISHED || isCancelled()) return;
        if (console.getWidth() == 0 && tries > 0) {
            console.postDelayed(() -> open(console, tries - 1), 50);
            return;
        }
        cover(console);
        try {
            dialog.show();
        } catch (WindowManager.BadTokenException e) {
            // its activity is gone
        }
    }

    private void cover(View console) {
        if (dialog == null || console.getWidth() == 0) return;
        Window window = dialog.getWindow();
        if (window == null) return;
        int[] at = new int[2];
        console.getLocationOnScreen(at);
        WindowManager.LayoutParams p = window.getAttributes();
        p.gravity = Gravity.TOP | Gravity.START;
        p.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        p.x = at[0];
        p.y = at[1];
        p.width = console.getWidth();
        p.height = console.getHeight();
        window.setAttributes(p);
    }

    private void close() {
        handler.removeCallbacks(timeout);
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (IllegalArgumentException e) {
            // its activity is gone
        }
    }

    @Override
    protected Boolean doInBackground(String... params) {
        Context context = contextWeakReference.get();
        return context != null ? EnvUtils.updateEnv(context) : null;
    }

    @Override
    protected void onPostExecute(Boolean success) {
        close();
        Context context = contextWeakReference.get();
        if (context == null) return;
        if (success == null || !success) {
            Toast.makeText(context, R.string.toast_updating_env_error, Toast.LENGTH_SHORT).show();
        } else if (context instanceof com.desktopecho.trixie.activity.MainActivity) {
            // a new trixie-battery: the one that runs ends with the old app
            Battery.start(context);
            ((com.desktopecho.trixie.activity.MainActivity) context).installIfMissing();
        }
    }
}
