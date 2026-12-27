package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.widget.TextView;

import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.flexbox.FlexboxLayout;

public final class SpeedPresetLayout extends FlexboxLayout {

    public SpeedPresetLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            int available = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            sizePresets(available);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void sizePresets(int available) {
        int columns = available >= minimumColumnWidth() * 4 ? 4 : 2;
        int width = available / columns;
        int extra = available % columns;
        for (int i = 0; i < getChildCount(); i++) {
            LayoutParams params = (LayoutParams) getChildAt(i).getLayoutParams();
            int cellWidth = width + (i % columns < extra ? 1 : 0);
            params.width = Math.max(0, cellWidth - params.getMarginStart() - params.getMarginEnd());
        }
    }

    private int minimumColumnWidth() {
        int minimum = ResUtil.dp2px(getContext(), 48);
        int width = minimum;
        for (int i = 0; i < getChildCount(); i++) {
            TextView preset = (TextView) getChildAt(i);
            LayoutParams params = (LayoutParams) preset.getLayoutParams();
            int textWidth = (int) Math.ceil(Layout.getDesiredWidth(preset.getText(), preset.getPaint()));
            int content = Math.max(minimum, textWidth + preset.getCompoundPaddingLeft() + preset.getCompoundPaddingRight());
            width = Math.max(width, content + params.getMarginStart() + params.getMarginEnd());
        }
        return width;
    }
}
