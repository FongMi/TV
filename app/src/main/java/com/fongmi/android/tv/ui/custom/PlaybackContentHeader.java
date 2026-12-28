package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;

import androidx.core.widget.NestedScrollView;

public final class PlaybackContentHeader extends NestedScrollView {

    public PlaybackContentHeader(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (MeasureSpec.getMode(heightSpec) == MeasureSpec.AT_MOST) {
            int height = MeasureSpec.getSize(heightSpec);
            int reservedForList = height / 4;
            heightSpec = MeasureSpec.makeMeasureSpec(height - reservedForList, MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthSpec, heightSpec);
    }
}
