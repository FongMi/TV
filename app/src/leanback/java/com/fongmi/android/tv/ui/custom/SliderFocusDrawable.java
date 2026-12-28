package com.fongmi.android.tv.ui.custom;

import com.google.android.material.focus.FocusRingDrawable;

public final class SliderFocusDrawable extends FocusRingDrawable {

    private static final int[] FOCUSED_STATE = {android.R.attr.state_enabled, android.R.attr.state_focused, android.R.attr.state_window_focused};

    public SliderFocusDrawable() {
        setFocusRingStateSet(FOCUSED_STATE);
    }
}
