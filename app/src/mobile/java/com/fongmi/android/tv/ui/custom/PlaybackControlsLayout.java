package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.RelativeLayout;

import com.fongmi.android.tv.R;

public final class PlaybackControlsLayout extends RelativeLayout {

    private boolean verticalHinge;
    private int hingeStart;
    private int hingeEnd;

    public PlaybackControlsLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setHinge(boolean vertical, int start, int end) {
        if (verticalHinge == vertical && hingeStart == start && hingeEnd == end) return;
        verticalHinge = vertical;
        hingeStart = start;
        hingeEnd = end;
        requestLayout();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        if (hingeEnd == 0) return;
        ViewGroup center = findViewById(R.id.center);
        if (verticalHinge) {
            int before = transportOffset(center, false);
            int after = transportOffset(center, true);
            center.offsetLeftAndRight(-before < after ? before : after);
        } else {
            avoidHorizontalHinge(center);
            avoidHorizontalHinge(findViewById(R.id.right));
            avoidHorizontalHinge(findViewById(R.id.danmakuControls));
        }
    }

    private int transportOffset(ViewGroup row, boolean after) {
        int offset = 0;
        int count = row.getChildCount();
        boolean reverse = after != (row.getLayoutDirection() == LAYOUT_DIRECTION_RTL);
        for (int i = 0; i < count; i++) {
            View button = row.getChildAt(reverse ? count - 1 - i : i);
            if (button.getVisibility() != VISIBLE) continue;
            int left = row.getLeft() + button.getLeft();
            int right = row.getLeft() + button.getRight();
            if (left + offset < hingeEnd && right + offset > hingeStart) offset = after ? hingeEnd - left : hingeStart - right;
        }
        return offset;
    }

    private void avoidHorizontalHinge(View view) {
        if (view.getTop() >= hingeEnd || view.getBottom() <= hingeStart) return;
        int before = hingeStart - view.getBottom();
        int after = hingeEnd - view.getTop();
        view.offsetTopAndBottom(-before < after ? before : after);
    }

    public boolean setFold(PlaybackFold fold) {
        boolean split = fold.isSplit();
        boolean book = fold.isBook();
        int height = split ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
        int center = split && !book ? TRUE : 0;
        LayoutParams params = (LayoutParams) getLayoutParams();
        if (params.height == height && params.getRule(CENTER_VERTICAL) == center) return false;
        params.height = height;
        params.addRule(CENTER_VERTICAL, center);
        setLayoutParams(params);
        layoutTransport(split, book);
        layoutBottom(split);
        layoutRight(split);
        return true;
    }

    private void layoutTransport(boolean split, boolean book) {
        View center = findViewById(R.id.center);
        LayoutParams params = (LayoutParams) center.getLayoutParams();
        params.addRule(CENTER_HORIZONTAL, split ? TRUE : 0);
        params.addRule(CENTER_IN_PARENT, split ? 0 : TRUE);
        params.addRule(BELOW, split ? R.id.top : 0);
        center.setLayoutParams(params);

        View play = center.findViewById(R.id.play);
        MarginLayoutParams margins = (MarginLayoutParams) play.getLayoutParams();
        int margin = getResources().getDimensionPixelSize(book ? R.dimen.playback_transport_book_margin : R.dimen.playback_transport_margin);
        margins.setMarginStart(margin);
        margins.setMarginEnd(margin);
        play.setLayoutParams(margins);
    }

    private void layoutBottom(boolean split) {
        View bottom = findViewById(R.id.bottom);
        LayoutParams params = (LayoutParams) bottom.getLayoutParams();
        params.addRule(ALIGN_PARENT_BOTTOM, split ? 0 : TRUE);
        params.addRule(BELOW, split ? R.id.center : 0);
        bottom.setLayoutParams(params);
    }

    private void layoutRight(boolean split) {
        View right = findViewById(R.id.right);
        LayoutParams params = (LayoutParams) right.getLayoutParams();
        params.addRule(CENTER_VERTICAL, split ? 0 : TRUE);
        params.addRule(ALIGN_TOP, split ? R.id.center : 0);
        right.setLayoutParams(params);
    }
}
