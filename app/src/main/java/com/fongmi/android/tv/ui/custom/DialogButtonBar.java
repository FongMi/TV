package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

public final class DialogButtonBar extends LinearLayout {

    private final int rowGravity;

    public DialogButtonBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        rowGravity = getGravity();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        View positive = findViewById(android.R.id.button1);
        View negative = findViewById(android.R.id.button2);
        int available = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight();
        sizeButtons(positive, negative, available);
        int rowWidth = getActionWidth(positive) + getActionWidth(negative) + getActionWidth(findViewById(android.R.id.button3));
        setStacked(rowWidth > available);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    private void sizeButtons(View positive, View negative, int available) {
        if (positive.getVisibility() != VISIBLE || negative.getVisibility() != VISIBLE) {
            setButtonSize(positive, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            setButtonSize(negative, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            return;
        }
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        positive.measure(unspecified, unspecified);
        negative.measure(unspecified, unspecified);
        int width = Math.max(positive.getMeasuredWidth(), negative.getMeasuredWidth());
        int margins = Math.max(getHorizontalMargins(positive), getHorizontalMargins(negative));
        width = Math.min(width, Math.max(available - margins, 0));
        int buttonWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY);
        positive.measure(buttonWidth, unspecified);
        negative.measure(buttonWidth, unspecified);
        int height = Math.max(positive.getMeasuredHeight(), negative.getMeasuredHeight());
        setButtonSize(positive, width, height);
        setButtonSize(negative, width, height);
    }

    private void setStacked(boolean stacked) {
        int orientation = stacked ? VERTICAL : HORIZONTAL;
        if (orientation == getOrientation()) return;
        setOrientation(orientation);
        setGravity(stacked ? Gravity.END : rowGravity);
        View spacer = findViewById(androidx.appcompat.R.id.spacer);
        if (spacer != null) spacer.setVisibility(stacked ? GONE : INVISIBLE);
        for (int index = getChildCount() - 2; index >= 0; index--) bringChildToFront(getChildAt(index));
    }

    private static int getActionWidth(View button) {
        if (button == null || button.getVisibility() != VISIBLE) return 0;
        int width = button.getLayoutParams().width;
        if (width == LayoutParams.WRAP_CONTENT) {
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            button.measure(unspecified, unspecified);
            width = button.getMeasuredWidth();
        }
        return width + getHorizontalMargins(button);
    }

    private static int getHorizontalMargins(View button) {
        LayoutParams params = (LayoutParams) button.getLayoutParams();
        return params.getMarginStart() + params.getMarginEnd();
    }

    private static void setButtonSize(View button, int width, int height) {
        LayoutParams params = (LayoutParams) button.getLayoutParams();
        params.width = width;
        params.height = height;
    }
}
