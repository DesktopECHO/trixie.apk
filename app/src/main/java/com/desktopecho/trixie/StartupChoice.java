package com.desktopecho.trixie;

import android.content.Context;
import android.text.Layout;
import android.text.StaticLayout;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.widget.AppCompatSpinner;

import java.util.Arrays;

/**
 * What automatic start starts with Android, as a list that drops down, and
 * what the choice does in a line below it: in App settings' Automatic start
 * and where a container is installed.
 */
public class StartupChoice extends LinearLayout {

    private static final String[] MODES = {PrefStore.AUTOSTART_SERVER,
            PrefStore.AUTOSTART_DESKTOP, PrefStore.AUTOSTART_LAUNCHER};
    private static final int[] TITLES = {R.string.title_autostart_server_preference,
            R.string.title_autostart_desktop_preference, R.string.launcher_title};
    private static final int[] SUMMARIES = {R.string.summary_autostart_server_preference,
            R.string.summary_autostart_desktop_preference, R.string.summary_launcher_preference};

    private final AppCompatSpinner list;

    /** @param mode the one chosen at first (PrefStore.AUTOSTART_...) */
    public StartupChoice(Context c, String mode) {
        super(c);
        setOrientation(VERTICAL);
        float dp = getResources().getDisplayMetrics().density;
        String[] titles = new String[TITLES.length];
        for (int i = 0; i < titles.length; i++) titles[i] = c.getString(TITLES[i]);
        list = new AppCompatSpinner(c);
        ArrayAdapter<String> entries =
                new ArrayAdapter<>(c, android.R.layout.simple_spinner_item, titles);
        entries.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        list.setAdapter(entries);
        list.setSelection(Math.max(0, Arrays.asList(MODES).indexOf(mode)));
        list.setMinimumHeight((int) (48 * dp));
        addView(list);
        // as high as the longest of them needs at this width, so the dialog
        // has room for each and keeps its size as another is chosen
        final TextView says = new TextView(c) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, MeasureSpec.UNSPECIFIED);
                int around = getPaddingLeft() + getPaddingRight();
                int high = 0;
                for (int summary : SUMMARIES)
                    high = Math.max(high, new StaticLayout(getContext().getString(summary), getPaint(),
                            Math.max(1, getMeasuredWidth() - around), Layout.Alignment.ALIGN_NORMAL,
                            getLineSpacingMultiplier(), getLineSpacingExtra(),
                            getIncludeFontPadding()).getHeight());
                setMeasuredDimension(getMeasuredWidth(), Math.max(getMeasuredHeight(),
                        high + getPaddingTop() + getPaddingBottom()));
            }
        };
        says.setPadding((int) (8 * dp), 0, 0, (int) (16 * dp));
        addView(says);
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                says.setText(SUMMARIES[position]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    /** The chosen one (PrefStore.AUTOSTART_...). */
    public String mode() {
        return MODES[list.getSelectedItemPosition()];
    }

    /** MODE's name. */
    public static String title(Context c, String mode) {
        return c.getString(TITLES[Math.max(0, Arrays.asList(MODES).indexOf(mode))]);
    }
}
