package com.desktopecho.trixie.fragment;

import android.content.Context;
import android.util.AttributeSet;

/**
 * Automatic start's row: as battery protection's, its checkbox turns it on
 * and off and a tap on the row opens its window, here also while it is off,
 * so what starts can be chosen before it is turned on.
 */
public class AutostartPreference extends BatteryPreference {

    public AutostartPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected boolean opensWhileOff() {
        return true;
    }
}
