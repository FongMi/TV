package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public final class DialogRecyclerView extends CustomRecyclerView {

    private final Rect rowBounds = new Rect();

    public DialogRecyclerView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    public void requestChildFocus(View child, View focused) {
        super.requestChildFocus(child, focused);
        if (!isComputingLayout()) revealRow(child, false);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        View child = getFocusedChild();
        if (child != null) revealRow(child, true);
    }

    private void revealRow(View child, boolean immediate) {
        rowBounds.set(0, 0, child.getWidth(), child.getHeight());
        requestChildRectangleOnScreen(child, rowBounds, immediate);
    }
}
