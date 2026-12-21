package com.desktopecho.trixie;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.StatFs;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.method.HideReturnsTransformationMethod;
import android.text.method.PasswordTransformationMethod;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Install's dialog: what is downloaded and the room there is for it, the
 * user's name and password, and what starts with Android. On a wide screen
 * the account and the start choice stand side by side; where the screen is
 * short (as the Rabbit R1's) they come one after the other, with Next and
 * Back.
 */
public class InstallDialog {

    /** What Install does once the dialog is answered. */
    public interface Then {
        void install(String autostartMode);
    }

    /** The start choice that turns automatic start off */
    public static final String OFF = "off";
    // The start choices, in the order shown
    private static final String[] MODES = {PrefStore.AUTOSTART_SERVER, PrefStore.AUTOSTART_DESKTOP,
            PrefStore.AUTOSTART_LAUNCHER, OFF};
    private static final int[] TITLES = {R.string.install_mode_server, R.string.install_mode_desktop,
            R.string.install_mode_launcher, R.string.install_mode_off};
    private static final int[] SUMMARIES = {R.string.summary_autostart_server_preference,
            R.string.summary_autostart_desktop_preference, R.string.summary_launcher_preference,
            R.string.install_mode_off_summary};
    // the same, in a line each, for a short screen
    private static final int[] SHORT_SUMMARIES = {R.string.install_mode_server_short,
            R.string.install_mode_desktop_short, R.string.install_mode_launcher_short,
            R.string.install_mode_off_summary};

    // A name Debian takes (useradd's own rule)
    private static final Pattern NAME = Pattern.compile("^[a-z_][a-z0-9_-]{0,31}$");
    // The image's own accounts and groups, which the user cannot be
    private static final List<String> TAKEN = Arrays.asList("_apt", "_ssh", "adm", "audio", "avahi",
            "backup", "bin", "cdrom", "clock", "crontab", "daemon", "dialout", "dip", "disk", "fax",
            "floppy", "games", "input", "irc", "kmem", "kvm", "list", "lp", "mail", "man", "messagebus",
            "netdev", "news", "nobody", "nogroup", "nqptp", "operator", "pihole", "plugdev", "proxy",
            "pulse", "pulse-access", "render", "root", "sasl", "sgx", "shadow", "shairport-sync", "src",
            "sshd", "ssl-cert", "staff", "sudo", "sync", "sys", "systemd-journal", "systemd-network",
            "tape", "tty", "unbound", "users", "utmp", "uucp", "video", "voice", "www-data", "xrdp");

    // What was typed and chosen, while the activity is made anew for a turn
    // of the screen (kept in the app's memory only: it holds the password)
    private static Bundle carried;

    private final Activity activity;
    private final Then then;
    private AlertDialog dialog;
    private CheckBox show;

    private View account, startup, columns;
    private EditText user, password;
    private TextView error, info;
    // the download and the free space, on one line
    private static final String BETWEEN = "  \u00b7  ";
    private RadioGroup modes;
    private boolean steps, onStartup;

    /**
     */
    public InstallDialog(Activity activity, Then then) {
        this.activity = activity;
        this.then = then;
    }

    /** Whether a dialog the screen's turn closed is to be shown again. */
    public static boolean carried() {
        return carried != null;
    }

    public boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * The screen turns: keep what was typed and chosen, for the dialog the
     * new activity shows (see carried()), and close this one.
     */
    public void keepForTurn() {
        if (!isShowing()) return;
        Bundle b = new Bundle();
        b.putString("user", user.getText().toString());
        b.putString("password", password.getText().toString());
        b.putBoolean("show", show.isChecked());
        b.putString("mode", chosenMode());
        b.putBoolean("onStartup", onStartup);
        carried = b;
        dialog.dismiss();
    }

    public void show() {
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_install, null);
        info = view.findViewById(R.id.install_info);
        columns = view.findViewById(R.id.install_columns);
        account = view.findViewById(R.id.install_account);
        startup = view.findViewById(R.id.install_startup);
        user = view.findViewById(R.id.install_user);
        password = view.findViewById(R.id.install_password);
        error = view.findViewById(R.id.install_error);
        modes = view.findViewById(R.id.install_modes);

        final Bundle was = carried;
        carried = null;
        user.setText(was != null ? was.getString("user") : PrefStore.getUserName(activity));
        if (was != null) password.setText(was.getString("password"));
        show = view.findViewById(R.id.install_show);
        show.setOnCheckedChangeListener((b, on) -> {
            int at = password.getSelectionEnd();
            password.setTransformationMethod(on ? HideReturnsTransformationMethod.getInstance()
                    : PasswordTransformationMethod.getInstance());
            password.setSelection(Math.max(0, at));
        });

        if (was != null) show.setChecked(was.getBoolean("show"));
        final TextView replacing = view.findViewById(R.id.install_replaces);
        replacing.setCompoundDrawablesRelativeWithIntrinsicBounds(
                ContextCompat.getDrawable(activity, R.drawable.ic_warning_24dp), null, null, null);
        // the warning only where a Debian is there now: root looks, as the
        // installation path may be one only root can see
        final String look = EnvUtils.lookAtInstall(activity);
        new Thread(() -> {
            String answer = RootShell.run(look + "echo $i", 10000);
            if (answer != null && answer.trim().equals("present"))
                activity.runOnUiThread(() -> replacing.setVisibility(View.VISIBLE));
        }).start();
        // the screen's shape: side by side where it is wide, one after the
        // other where it is short
        Configuration conf = activity.getResources().getConfiguration();
        boolean wide = conf.screenWidthDp >= 560 && conf.screenWidthDp > conf.screenHeightDp;
        steps = !wide && conf.screenHeightDp < 640;
        if (wide) {
            ((LinearLayout) columns).setOrientation(LinearLayout.HORIZONTAL);
            float dp = activity.getResources().getDisplayMetrics().density;
            for (View column : new View[]{account, startup}) {
                // the account needs less room than the choices' descriptions
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, column == account ? 4 : 6);
                lp.setMarginEnd(column == account ? (int) (72 * dp) : 0);
                lp.setMarginStart(column == startup ? (int) (12 * dp) : 0);
                column.setLayoutParams(lp);
            }
        }
        if (wide) {
            // the warning under the account, where the column is shorter
            ViewGroup from = (ViewGroup) replacing.getParent();
            from.removeView(replacing);
            ((ViewGroup) account).addView(replacing);
        }
        if (!wide) {
            // one column: the name and password need no more than this
            float dp = activity.getResources().getDisplayMetrics().density;
            int most = (int) (Math.min(320, conf.screenWidthDp * 0.6f) * dp);
            for (View field : new View[]{user, password}) {
                ViewGroup.LayoutParams lp = field.getLayoutParams();
                lp.width = most;
                field.setLayoutParams(lp);
            }
        }
        if (steps) startup.setVisibility(View.GONE);
        addModes(was != null ? was.getString("mode") : null);
        describeDownload();

        // On a short screen the second step has two buttons, as the first:
        // Install, and Back where Cancel was. Some ROMs (the R1's) draw tall
        // buttons, and a third would not fit.
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(R.string.install_title)
                .setIcon(R.drawable.ic_download_24dp)
                .setView(view)
                .setCancelable(false)
                .setPositiveButton(steps ? R.string.install_next : R.string.install_install, null)
                .setNegativeButton(android.R.string.cancel, null);
        dialog = builder.create();
        if (dialog.getWindow() != null)
            // the keyboard only once a field is tapped, and the dialog keeps
            // its size: it slides up only where the keyboard would cover the
            // field being typed in
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.setOnShowListener(d -> {
            final Button go = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            final Button no = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            final Runnable toAccount = () -> {
                onStartup = false;
                startup.setVisibility(View.GONE);
                account.setVisibility(View.VISIBLE);
                go.setText(R.string.install_next);
                no.setText(android.R.string.cancel);
                info.setVisibility(View.VISIBLE);
            };
            // Next and Install stay off while the name or password will not do
            android.text.TextWatcher watch = new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence t, int a, int b, int c) {}
                public void onTextChanged(CharSequence t, int a, int b, int c) {}
                public void afterTextChanged(android.text.Editable e) {
                    allow(go, checked());
                }
            };
            user.addTextChangedListener(watch);
            password.addTextChangedListener(watch);
            allow(go, checked());
            go.setOnClickListener(v -> {
                if (steps && !onStartup) {
                    if (!checked()) return;
                    onStartup = true;
                    account.setVisibility(View.GONE);
                    startup.setVisibility(View.VISIBLE);
                    info.setVisibility(View.GONE);
                    go.setText(R.string.install_install);
                    no.setText(R.string.install_back);
                    return;
                }
                if (!checked()) {
                    if (steps) toAccount.run();
                    return;
                }
                PrefStore.setAccount(activity, user.getText().toString(), password.getText().toString());
                dialog.dismiss();
                then.install(chosenMode());
            });
            no.setOnClickListener(v -> {
                if (steps && onStartup) toAccount.run();
                else dialog.cancel();
            });
            // back on the start choice, where the turn left it
            if (steps && was != null && was.getBoolean("onStartup")) go.performClick();
        });
        dialog.show();
        if (wide && dialog.getWindow() != null) {
            // room for both columns
            float dp = activity.getResources().getDisplayMetrics().density;
            int width = Math.min((int) (conf.screenWidthDp * dp * 0.95f), (int) (920 * dp));
            dialog.getWindow().setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    /** The start choices, each a box with its name and what it does. */
    private void addModes(String chosen) {
        // Server first, whatever was chosen before
        String current = chosen != null ? chosen : PrefStore.AUTOSTART_SERVER;
        float dp = activity.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MODES.length; i++) {
            String title = activity.getString(TITLES[i]);
            // on a short screen a line each, so the choice fits with its buttons
            String summary = activity.getString(steps ? SHORT_SUMMARIES[i] : SUMMARIES[i]);
            SpannableString text = new SpannableString(title + "\n" + summary);
            text.setSpan(new StyleSpan(android.graphics.Typeface.BOLD), 0, title.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new RelativeSizeSpan(0.85f), title.length() + 1, text.length(),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            RadioButton choice = new RadioButton(activity);
            choice.setId(View.generateViewId());
            choice.setTag(MODES[i]);
            choice.setText(text);
            choice.setBackgroundResource(R.drawable.install_choice);
            int pad = (int) ((steps ? 3 : 6) * dp);
            choice.setPadding((int) (6 * dp), pad, (int) (10 * dp), pad);
            RadioGroup.LayoutParams lp = new RadioGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) ((steps ? 4 : 6) * dp);
            modes.addView(choice, lp);
            if (MODES[i].equals(current)) choice.setChecked(true);
        }
    }

    private String chosenMode() {
        View chosen = modes.findViewById(modes.getCheckedRadioButtonId());
        return chosen == null ? PrefStore.AUTOSTART_SERVER : (String) chosen.getTag();
    }

    /** The button on or off, and dimmed while off (its style has no look for off). */
    private static void allow(Button go, boolean on) {
        go.setEnabled(on);
        go.setAlpha(on ? 1f : 0.4f);
    }

    /**
     * Whether the name and the password will do. A name that will not is
     * said why as it is typed; an empty name or password only keeps the
     * button off.
     */
    private boolean checked() {
        String name = user.getText().toString();
        String pw = password.getText().toString();
        int why = 0;
        if (name.isEmpty())
            why = -1;
        else if (name.startsWith("aid_") || TAKEN.contains(name))
            why = R.string.install_error_taken;
        else if (!NAME.matcher(name).matches())
            why = R.string.install_error_name;
        else if (pw.isEmpty())
            why = -1;
        error.setVisibility(why > 0 ? View.VISIBLE : View.GONE);
        if (why > 0) error.setText(why);
        return why == 0;
    }

    /**
     * The download's size (the server's answer, once it is in) and the room
     * on the device; for an image on the device, its name.
     */
    private void describeDownload() {
        final String source = PrefStore.getSourcePath(activity);
        final String free = freeSpace();
        final boolean web = source.startsWith("http://") || source.startsWith("https://");
        if (!web) {
            info.setText(activity.getString(R.string.install_image, source) + BETWEEN + free);
            return;
        }
        info.setText(activity.getString(R.string.install_download_unknown) + BETWEEN + free);
        new Thread(() -> {
            long size = -1;
            HttpURLConnection http = null;
            try {
                // GitHub sends the file from another host: follow it there
                URL url = new URL(source);
                for (int hop = 0; hop < 5; hop++) {
                    http = (HttpURLConnection) url.openConnection();
                    http.setRequestMethod("HEAD");
                    http.setInstanceFollowRedirects(false);
                    http.setConnectTimeout(8000);
                    http.setReadTimeout(8000);
                    int code = http.getResponseCode();
                    if (code >= 300 && code < 400 && http.getHeaderField("Location") != null) {
                        url = new URL(url, http.getHeaderField("Location"));
                        http.disconnect();
                        continue;
                    }
                    if (code == 200) size = http.getContentLength() > 0 ? http.getContentLength()
                            : parse(http.getHeaderField("Content-Length"));
                    break;
                }
            } catch (Exception e) {
                // offline: the usual size stays
            } finally {
                if (http != null) http.disconnect();
            }
            if (size <= 0) return;
            final String download = activity.getString(R.string.install_download,
                    Formatter.formatShortFileSize(activity, size));
            activity.runOnUiThread(() -> info.setText(download + BETWEEN + free));
        }).start();
    }

    private static long parse(String number) {
        try {
            return number == null ? -1 : Long.parseLong(number.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String freeSpace() {
        try {
            StatFs fs = new StatFs(PrefStore.getEnvDir(activity));
            return activity.getString(R.string.install_free,
                    Formatter.formatShortFileSize(activity, fs.getAvailableBytes()));
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
