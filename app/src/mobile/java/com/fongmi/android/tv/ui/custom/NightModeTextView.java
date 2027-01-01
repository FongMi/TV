package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.util.AttributeSet;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;

public class NightModeTextView extends ThemeTextView {

    private final int style;
    private Resources.Theme theme;
    private int nightMode;

    public NightModeTextView(@NonNull Context context, @NonNull AttributeSet attrs) {
        super(context, attrs);
        style = attrs.getStyleAttribute();
        theme = getContext().getTheme();
        nightMode = ResUtil.getNightMode(getContext());
    }

    @Override
    protected void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        updateColors();
    }

    @Override
    protected void updateColors() {
        int mode = ResUtil.getNightMode(getContext());
        Resources.Theme current = getContext().getTheme();
        if (nightMode == mode && theme == current) return;
        nightMode = mode;
        theme = current;
        TypedArray colors = theme.obtainStyledAttributes(style, R.styleable.NightModeTextView);
        try {
            setBackground(colors.getDrawable(R.styleable.NightModeTextView_android_background));
            setTextColor(colors.getColorStateList(R.styleable.NightModeTextView_android_textColor));
        } finally {
            colors.recycle();
        }
    }
}
