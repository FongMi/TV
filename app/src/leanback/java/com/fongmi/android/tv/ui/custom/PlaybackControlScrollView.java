package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.widget.HorizontalScrollView;

import androidx.annotation.Nullable;

public final class PlaybackControlScrollView extends HorizontalScrollView {

    public PlaybackControlScrollView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
        if (getChildCount() == 0) return 0;
        int scrollX = getScrollX();
        int left = scrollX + getPaddingLeft();
        int right = scrollX + getWidth() - getPaddingRight();
        int leftDelta = rect.left - left;
        int rightDelta = rect.right - right;
        if (leftDelta > 0 && rightDelta > 0) return Math.min(Math.min(leftDelta, rightDelta), getChildAt(0).getRight() - right);
        if (leftDelta < 0 && rightDelta < 0) return Math.max(Math.max(leftDelta, rightDelta), -scrollX);
        return 0;
    }
}
