package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;

import com.google.android.material.textview.MaterialTextView;

public abstract class ThemeTextView extends MaterialTextView {

    protected ThemeTextView(@NonNull Context context, @NonNull AttributeSet attrs) {
        super(context, attrs);
    }

    protected abstract void updateColors();

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateColors();
    }

    public static void updateColors(View view) {
        if (view instanceof ThemeTextView text) text.updateColors();
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) updateColors(group.getChildAt(i));
    }
}
