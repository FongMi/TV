package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.R;
import com.google.android.material.color.MaterialColors;

public class VodRemarkView extends ThemeTextView {

    public VodRemarkView(@NonNull Context context, @NonNull AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void updateColors() {
        int textColor = MaterialColors.getColor(this, R.attr.colorOnDialogAccent);
        if (getCurrentTextColor() != textColor) setTextColor(textColor);
        int backgroundColor = getResources().getColor(R.color.vod_remark_background, getContext().getTheme());
        GradientDrawable background = (GradientDrawable) getBackground();
        if (background.getColor().getDefaultColor() == backgroundColor) return;
        background.mutate();
        background.setColor(backgroundColor);
    }
}
