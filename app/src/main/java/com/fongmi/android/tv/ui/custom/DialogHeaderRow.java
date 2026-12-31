package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.LinearLayoutCompat;

import com.fongmi.android.tv.utils.Util;

import java.util.ArrayList;

public final class DialogHeaderRow extends LinearLayoutCompat {

    public DialogHeaderRow(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void addFocusables(ArrayList<View> views, int direction, int focusableMode) {
        if (Util.isLeanback() && (direction == FOCUS_LEFT || direction == FOCUS_RIGHT) && !hasFocus() && getRootView().hasFocus()) return;
        super.addFocusables(views, direction, focusableMode);
    }
}
