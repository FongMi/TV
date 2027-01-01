package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.ResUtil;

public class LiveListItem extends LinearLayoutCompat {

    private int nightMode;

    public LiveListItem(@NonNull Context context, @NonNull AttributeSet attrs) {
        super(context, attrs);
        nightMode = ResUtil.getNightMode(getContext());
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
    }

    @Override
    protected void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        updateColors();
    }

    private void updateColors() {
        int mode = ResUtil.getNightMode(getContext());
        if (nightMode == mode) return;
        nightMode = mode;
        TextView name = findViewById(R.id.name);
        TextView number = findViewById(R.id.number);
        ColorStateList colors = getContext().getColorStateList(R.color.selector_text);
        name.setTextColor(colors);
        if (number != null) number.setTextColor(colors);
        View background = number == null ? name : this;
        background.setBackground(getContext().getDrawable(R.drawable.shape_live));
    }
}
