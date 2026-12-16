package com.desktopecho.trixie.fragment;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.SharedPreferences.OnSharedPreferenceChangeListener;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.desktopecho.trixie.Battery;
import com.desktopecho.trixie.EnvUtils;
import com.desktopecho.trixie.GpuDriver;
import com.desktopecho.trixie.PrefStore;
import com.desktopecho.trixie.R;
import com.desktopecho.trixie.RemoveEnvTask;
import com.desktopecho.trixie.UpdateEnvTask;
import com.desktopecho.trixie.receiver.BootReceiver;
import com.freerdp.freerdpcore.presentation.ApplicationSettingsActivity;

public class SettingsFragment extends PreferenceFragmentCompat implements
        OnSharedPreferenceChangeListener, Preference.OnPreferenceClickListener {

    /**
     * How every setting of the app is laid out: its text starts at the
     * screen's edge (no room kept for an icon none of them has), and a
     * checkbox stands clear of the text.
     */
    public static void layOut(androidx.preference.PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            androidx.preference.Preference p = group.getPreference(i);
            p.setIconSpaceReserved(false);
            if (p instanceof androidx.preference.CheckBoxPreference
                    && p.getWidgetLayoutResource() != R.layout.preference_widget_battery)
                p.setWidgetLayoutResource(R.layout.preference_widget_checkbox);
            if (p instanceof androidx.preference.PreferenceGroup)
                layOut((androidx.preference.PreferenceGroup) p);
        }
    }

    @Override
    public void setPreferenceScreen(androidx.preference.PreferenceScreen screen) {
        if (screen != null) layOut(screen);
        super.setPreferenceScreen(screen);
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        getPreferenceManager().setSharedPreferencesName(PrefStore.getSettingsSharedName());
        setPreferencesFromResource(R.xml.settings, rootKey);
        gpuEntries();
        initSummaries(getPreferenceScreen());
        AutostartPreference autostart = findPreference("autostart_on");
        if (autostart != null) {
            autostart.setOnLimits(this::autostartDialog);
            autostartSummary();
        }
        BatteryPreference battery = findPreference("battery_on");
        if (battery != null) {
            // A device without a battery (a TV box, a board) has no charge limit.
            if (Battery.present(getContext())) {
                battery.setOnLimits(this::batteryDialog);
                batterySummary();
            } else {
                // off as well, also in cli.conf
                if (battery.isChecked()) {
                    battery.setChecked(false);
                    PrefStore.dumpSettings(getContext());
                }
                battery.setEnabled(false);
                battery.setSummary(R.string.summary_battery_none);
            }
        }
    }

    /**
     * The GPU setting's entries: automatic, with what it takes on this
     * device, and what else works here.
     */
    private void gpuEntries() {
        ListPreference gpu = findPreference("gpu_driver");
        if (gpu == null) return;
        java.util.List<String> values = GpuDriver.choices(getContext(), gpu.getValue());
        String[] names = new String[values.size()];
        for (int i = 0; i < names.length; i++) names[i] = GpuDriver.name(values.get(i));
        String automatic = GpuDriver.automatic(getContext());
        names[0] = automatic == null ? getString(R.string.gpu_automatic)
                : getString(R.string.gpu_automatic_takes, GpuDriver.name(automatic));
        gpu.setEntries(names);
        gpu.setEntryValues(values.toArray(new String[0]));
    }

    // What automatic start can start, as its window lists it
    private static final String[] AUTOSTART_MODES = {PrefStore.AUTOSTART_SERVER,
            PrefStore.AUTOSTART_DESKTOP, PrefStore.AUTOSTART_LAUNCHER};
    private static final int[] AUTOSTART_TITLES = {R.string.title_autostart_server_preference,
            R.string.title_autostart_desktop_preference, R.string.launcher_title};
    private static final int[] AUTOSTART_SUMMARIES = {R.string.summary_autostart_server_preference,
            R.string.summary_autostart_desktop_preference, R.string.summary_launcher_preference};

    private int autostartMode() {
        return java.util.Arrays.asList(AUTOSTART_MODES).indexOf(PrefStore.getAutostartMode(getContext()));
    }

    /**
     * Automatic start's line: what starts, and after how long, while it is
     * on, or off.
     */
    private void autostartSummary() {
        AutostartPreference autostart = findPreference("autostart_on");
        if (autostart == null) return;
        String what = getString(AUTOSTART_TITLES[autostartMode()]);
        int delay = PrefStore.getAutostartDelay(getContext());
        autostart.setSummaryOff(R.string.summary_autostart_off);
        autostart.setSummaryOn(delay > 0 ? getString(R.string.summary_autostart_delay, what, delay) : what);
    }

    /**
     * Automatic start's window: what starts with Android, and the delay.
     * Its checkbox in the list turns it on, not this.
     */
    private void autostartDialog() {
        final Context c = getContext();
        if (c == null) return;
        float dp = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout layout = new android.widget.LinearLayout(c);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (24 * dp);
        layout.setPadding(pad, (int) (16 * dp), pad, 0);

        String[] titles = new String[AUTOSTART_TITLES.length];
        for (int i = 0; i < titles.length; i++) titles[i] = getString(AUTOSTART_TITLES[i]);
        final androidx.appcompat.widget.AppCompatSpinner what = new androidx.appcompat.widget.AppCompatSpinner(c);
        android.widget.ArrayAdapter<String> list =
                new android.widget.ArrayAdapter<>(c, android.R.layout.simple_spinner_item, titles);
        list.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        what.setAdapter(list);
        what.setSelection(autostartMode());
        what.setMinimumHeight((int) (48 * dp));
        layout.addView(what);
        // what the choice does, below it; two lines high whatever it says
        final android.widget.TextView says = new android.widget.TextView(c);
        says.setPadding((int) (8 * dp), 0, 0, (int) (16 * dp));
        says.setMinLines(2);
        layout.addView(says);
        what.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, android.view.View view,
                                       int position, long id) {
                says.setText(AUTOSTART_SUMMARIES[position]);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
            }
        });
        android.widget.TextView after = new android.widget.TextView(c);
        after.setText(R.string.dialog_title_autostart_delay_preference);
        layout.addView(after);
        final android.widget.EditText delay =
                numberField(c, String.valueOf(PrefStore.getAutostartDelay(c)));
        layout.addView(delay, numberWidth(delay), android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.addView(layout);
        new AlertDialog.Builder(c)
                .setTitle(R.string.title_autostart_preference)
                .setView(scroll)
                .setPositiveButton(android.R.string.ok, (dialog, id) -> {
                    com.desktopecho.trixie.TrixieLauncher.setAutostart(c, PrefStore.isAutostart(c),
                            AUTOSTART_MODES[what.getSelectedItemPosition()],
                            Math.max(0, number(delay.getText().toString(), 0)));
                    autostartSummary();
                })
                .setNegativeButton(android.R.string.cancel, (dialog, id) -> dialog.cancel())
                .show();
    }

    /**
     * Battery protection's line: its maximum and minimum while it is on, or off.
     */
    private void batterySummary() {
        BatteryPreference battery = findPreference("battery_on");
        if (battery == null || !battery.isEnabled()) return;
        int max = number(PrefStore.getBatteryMax(getContext()), 50);
        battery.setSummaryOff(R.string.summary_battery_max_off);
        battery.setSummaryOn(getString(R.string.summary_battery_max, String.valueOf(max),
                PrefStore.getBatteryMin(getContext())));
    }

    /**
     * One dialog for battery protection's maximum and minimum charge.
     */
    private void batteryDialog() {
        final Context c = getContext();
        if (c == null) return;
        float dp = getResources().getDisplayMetrics().density;
        // the two on one line: [30] % to [50] %
        android.widget.LinearLayout layout = new android.widget.LinearLayout(c);
        int pad = (int) (24 * dp);
        layout.setPadding(pad, (int) (18 * dp), pad, 0);
        final android.widget.EditText min = batteryField(c, layout, R.string.dialog_battery_min,
                PrefStore.getBatteryMin(c));
        layout.addView(batteryText(c, min, getString(R.string.dialog_battery_to)));
        final android.widget.EditText max = batteryField(c, layout, R.string.dialog_battery_max,
                PrefStore.getBatteryMax(c));
        new AlertDialog.Builder(c)
                .setTitle(R.string.title_battery_max_preference)
                .setMessage(R.string.dialog_message_battery_preference)
                .setView(layout)
                .setPositiveButton(android.R.string.ok, (dialog, id) ->
                        setBattery(max.getText().toString(), min.getText().toString()))
                .setNegativeButton(android.R.string.cancel, (dialog, id) -> dialog.cancel())
                .show();
    }

    /** Text beside a field, as large as what is in the field. */
    private static android.widget.TextView batteryText(Context c, android.widget.EditText field,
                                                      String value) {
        android.widget.TextView text = new android.widget.TextView(c);
        text.setText(value);
        text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, field.getTextSize());
        int side = (int) (6 * c.getResources().getDisplayMetrics().density);
        // the % right at its number
        text.setPadding("%".equals(value) ? 0 : side, 0, side, 0);
        return text;
    }

    private static android.widget.EditText numberField(Context c, String value) {
        final android.widget.EditText edit = new android.widget.EditText(c);
        edit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        edit.setSingleLine(true);
        edit.setText(value);
        edit.setSelectAllOnFocus(true);
        edit.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                android.view.ViewGroup.LayoutParams size = edit.getLayoutParams();
                if (size == null) return;
                size.width = numberWidth(edit);
                edit.setLayoutParams(size);
            }
        });
        return edit;
    }

    /** As wide as its digits (one, when it is empty), and the cursor after them. */
    private static int numberWidth(android.widget.EditText edit) {
        String text = edit.getText().length() > 0 ? edit.getText().toString() : "0";
        return (int) Math.ceil(edit.getPaint().measureText(text)
                + 2 * edit.getResources().getDisplayMetrics().density)
                + edit.getPaddingLeft() + edit.getPaddingRight();
    }

    /** A field for a percentage, with its % beside it. */
    private static android.widget.EditText batteryField(Context c, android.widget.LinearLayout layout,
                                                       int label, String value) {
        android.widget.EditText edit = numberField(c, value);
        // for a screen reader: the message says which is which
        edit.setContentDescription(c.getString(label));
        edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
        // the number next to its %
        edit.setGravity(android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL);
        edit.setPadding(edit.getPaddingLeft(), 0, edit.getPaddingRight(), edit.getPaddingBottom());
        layout.addView(edit, numberWidth(edit), android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        layout.addView(batteryText(c, edit, "%"));
        return edit;
    }

    /**
     * Keeps the minimum charge 10 to 95% (20% below the maximum when not
     * given), and the maximum the minimum plus 5% to 100%, which
     * trixie-battery reads from cli.conf. Its checkbox turns battery
     * protection on and off.
     */
    private void setBattery(String maxText, String minText) {
        Context c = getContext();
        if (c == null) return;
        int max = number(maxText, 50);
        int min = Math.max(10, Math.min(95, number(minText, max - 20)));
        max = Math.max(min + 5, Math.min(100, max));
        c.getSharedPreferences(PrefStore.getSettingsSharedName(), Context.MODE_PRIVATE).edit()
                .putString("battery_max", String.valueOf(max))
                .putString("battery_min", String.valueOf(min))
                .apply();
        batterySummary();
        PrefStore.dumpSettings(c);
        // on again: started (off, it ends by itself)
        Battery.start(c);
    }

    private static int number(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException | NullPointerException e) {
            return fallback;
        }
    }

    @Override
    public void onResume() {
        super.onResume();

        // turned off elsewhere meanwhile (volume down held, HomeChooser)
        AutostartPreference autostart = findPreference("autostart_on");
        if (autostart != null) autostart.setChecked(PrefStore.isAutostart(getContext()));
        // the container may have started meanwhile and found what works
        gpuEntries();
        setSummary(findPreference("gpu_driver"), true);

        getPreferenceScreen().getSharedPreferences()
                .registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onPause() {
        super.onPause();

        getPreferenceScreen().getSharedPreferences()
                .unregisterOnSharedPreferenceChangeListener(this);
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        switch (preference.getKey()) {
            case "installenv":
                updateEnvDialog();
                return true;
            case "removeenv":
                removeEnvDialog();
                return true;
            default:
                return false;
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
        Preference pref = findPreference(key);
        setSummary(pref, true);
        switch (key) {
            case "battery_on":
                PrefStore.dumpSettings(getContext());
                // on again: started (off, it ends by itself)
                Battery.start(getContext());
                break;
            case "gpu_driver":
                // the container's start reads it from cli.conf
                PrefStore.dumpSettings(getContext());
                Toast.makeText(getContext(), R.string.toast_gpu_next_start, Toast.LENGTH_LONG).show();
                break;
            case "theme":
                // the desktop viewer follows it before Android 10
                ApplicationSettingsActivity.applyNightMode(getContext());
                break;
            case "is_telnet":
                // start/stop telnetd
                EnvUtils.execService(getContext(), "telnetd", null);
                break;
            case "telnet_port":
                // restart telnetd
                EnvUtils.execService(getContext(), "telnetd", "restart");
                break;
            case "telnet_localhost":
                // restart telnetd
                EnvUtils.execService(getContext(), "telnetd", "restart");
                break;
            case "autostart_on":
                // ticked or cleared: the launcher, if that is what starts, too
                com.desktopecho.trixie.TrixieLauncher.autostartChanged(getContext(),
                        !PrefStore.isAutostart(getContext()) && PrefStore.AUTOSTART_LAUNCHER.equals(
                                PrefStore.getAutostartMode(getContext())));
                break;
        }
    }

    private void initSummaries(PreferenceGroup pg) {
        for (int i = 0; i < pg.getPreferenceCount(); ++i) {
            Preference p = pg.getPreference(i);
            if (p instanceof PreferenceGroup)
                initSummaries((PreferenceGroup) p);
            else
                setSummary(p, false);
            if (p instanceof PreferenceScreen)
                p.setOnPreferenceClickListener(this);
        }
    }

    private void setSummary(Preference pref, boolean init) {
        if (pref instanceof EditTextPreference) {
            EditTextPreference editPref = (EditTextPreference) pref;
            pref.setSummary(editPref.getText());

            switch (editPref.getKey()) {
                case "env_dir":
                    if (!init) {
                        editPref.setText(PrefStore.getEnvDir(getContext()));
                        pref.setSummary(editPref.getText());
                    }
                    break;
                case "logfile":
                    if (!init) {
                        editPref.setText(PrefStore.getLogFile(getContext()));
                        pref.setSummary(editPref.getText());
                    }
                    break;
            }
        }

        if (pref instanceof ListPreference) {
            ListPreference listPref = (ListPreference) pref;
            pref.setSummary(listPref.getEntry());
        }

        if (pref instanceof CheckBoxPreference) {
            CheckBoxPreference checkPref = (CheckBoxPreference) pref;

            if (checkPref.getKey().equals("logger") && checkPref.isChecked() && init) {
                requestWritePermissions();
            }
        }
    }

    private void updateEnvDialog() {
        final Context context = getContext();
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.title_installenv_preference)
                .setMessage(R.string.message_installenv_confirm_dialog)
                .setIcon(R.drawable.ic_warning_24dp)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> new UpdateEnvTask(context).execute())
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel()).show();
    }

    private void removeEnvDialog() {
        final Context context = getContext();
        new AlertDialog.Builder(getContext())
                .setTitle(R.string.title_removeenv_preference)
                .setMessage(R.string.message_removeenv_confirm_dialog)
                .setIcon(R.drawable.ic_warning_24dp)
                .setCancelable(false)
                .setPositiveButton(android.R.string.yes,
                        (dialog, id) -> new RemoveEnvTask(context).execute())
                .setNegativeButton(android.R.string.no,
                        (dialog, id) -> dialog.cancel()).show();
    }

    /**
     * Request permission for write to storage
     */
    private void requestWritePermissions() {
        int REQUEST_WRITE_STORAGE = 112;
        boolean hasPermission = (ContextCompat.checkSelfPermission(getContext(),
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED);
        if (!hasPermission) {
            ActivityCompat.requestPermissions(getActivity(),
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_WRITE_STORAGE);
        }
    }
}
