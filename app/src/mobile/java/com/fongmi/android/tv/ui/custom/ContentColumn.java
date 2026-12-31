package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;

import androidx.appcompat.widget.LinearLayoutCompat;

public final class ContentColumn extends LinearLayoutCompat {

    private final int maxWidth;

    public ContentColumn(Context context, AttributeSet attrs) {
        super(context, attrs);
        TypedArray attributes = context.obtainStyledAttributes(attrs, new int[]{android.R.attr.maxWidth});
        maxWidth = attributes.getDimensionPixelSize(0, Integer.MAX_VALUE);
        attributes.recycle();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int extra = Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - maxWidth);
        int start = extra / 2;
        int end = extra - start;
        if (getPaddingStart() != start || getPaddingEnd() != end) setPaddingRelative(start, getPaddingTop(), end, getPaddingBottom());
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
