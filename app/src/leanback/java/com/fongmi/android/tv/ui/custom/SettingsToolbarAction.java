package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;

public final class SettingsToolbarAction extends MaterialTextView {

    public SettingsToolbarAction(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void addFocusables(ArrayList<View> views, int direction, int focusableMode) {
        if ((direction == FOCUS_LEFT || direction == FOCUS_RIGHT) && getRootView().hasFocus() && !toolbarHasFocus()) return;
        super.addFocusables(views, direction, focusableMode);
    }

    private boolean toolbarHasFocus() {
        for (ViewParent parent = getParent(); parent != null; parent = parent.getParent()) {
            if (parent instanceof Toolbar toolbar) return toolbar.hasFocus();
        }
        return false;
    }
}
