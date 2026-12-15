package com.desktopecho.trixie.fragment;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.preference.CheckBoxPreference;
import androidx.preference.PreferenceViewHolder;

/**
 * Battery protection's row: its checkbox turns protection on and off, and a
 * tap on the row, while it is on, opens the charge limits. Off, the row is
 * greyed out but for the checkbox.
 */
public class BatteryPreference extends CheckBoxPreference {

    private Runnable onLimits;

    public BatteryPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        setWidgetLayoutResource(com.desktopecho.trixie.R.layout.preference_widget_battery);
    }

    void setOnLimits(Runnable onLimits) {
        this.onLimits = onLimits;
    }

    private void toggle() {
        boolean on = !isChecked();
        if (callChangeListener(on)) setChecked(on);
    }

    // Whether the row opens its window while it is off; it is not grey then
    protected boolean opensWhileOff() {
        return false;
    }

    @Override
    protected void onClick() {
        if ((isChecked() || opensWhileOff()) && onLimits != null) onLimits.run();
        else toggle();
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        // the checkbox and the space around it, right of the divider
        View box = holder.findViewById(android.R.id.widget_frame);
        if (box != null) {
            if (isEnabled()) {
                box.setOnClickListener(v -> toggle());
            } else {
                box.setOnClickListener(null);
                box.setClickable(false);
            }
        }
        float alpha = isEnabled() && !isChecked() && !opensWhileOff() ? 0.38f : 1f;
        View title = holder.findViewById(android.R.id.title);
        View summary = holder.findViewById(android.R.id.summary);
        if (title != null) title.setAlpha(alpha);
        if (summary != null) summary.setAlpha(alpha);
    }
}
