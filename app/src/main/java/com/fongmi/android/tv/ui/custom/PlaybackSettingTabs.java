package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.util.AttributeSet;
import android.util.SparseIntArray;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.shape.ShapeAppearanceModel;

import java.util.ArrayList;
import java.util.List;

public final class PlaybackSettingTabs extends MaterialButtonToggleGroup {

    private final List<MaterialButton> tabs = new ArrayList<>();
    private final SparseIntArray nextFocusDownIds = new SparseIntArray();
    private int firstRowCount;
    private int firstRowHeight;
    private int secondRowHeight;

    public PlaybackSettingTabs(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        for (int i = 0; i < getChildCount(); i++) {
            MaterialButton tab = (MaterialButton) getChildAt(i);
            tab.setSingleLine(false);
            tab.setEllipsize(null);
            if (tab.getNextFocusDownId() != NO_ID) nextFocusDownIds.put(tab.getId(), tab.getNextFocusDownId());
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int preferredWidth = measureTabs();
        int width = resolveSize(preferredWidth, widthMeasureSpec);
        int count = tabs.size();
        firstRowCount = preferredWidth <= width ? count : (count + 1) / 2;
        firstRowHeight = measureRow(0, firstRowCount, width);
        secondRowHeight = measureRow(firstRowCount, count, width);
        setMeasuredDimension(width, resolveSize(firstRowHeight + secondRowHeight, heightMeasureSpec));
    }

    private int measureTabs() {
        tabs.clear();
        int width = 0;
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = 0; i < getChildCount(); i++) {
            MaterialButton tab = (MaterialButton) getChildAt(i);
            if (tab.getVisibility() == GONE) continue;
            tab.measure(unspecified, unspecified);
            if (!tabs.isEmpty()) width -= strokeOverlap(tabs.get(tabs.size() - 1), tab);
            width += tab.getMeasuredWidth();
            tabs.add(tab);
        }
        return width;
    }

    private int measureRow(int start, int end, int width) {
        if (start == end) return 0;
        int preferredWidth = 0;
        int widest = 0;
        for (int i = start; i < end; i++) {
            MaterialButton tab = tabs.get(i);
            int tabWidth = tab.getMeasuredWidth();
            if (i > start) width += strokeOverlap(tabs.get(i - 1), tab);
            preferredWidth += tabWidth;
            widest = Math.max(widest, tabWidth);
        }
        boolean equalWidths = firstRowCount < tabs.size() && widest <= width / (end - start);
        int height = 0;
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        for (int i = start; i < end; i++) {
            MaterialButton tab = tabs.get(i);
            int preferred = tab.getMeasuredWidth();
            int tabWidth = equalWidths ? width / (end - i) : width * preferred / preferredWidth;
            tab.measure(MeasureSpec.makeMeasureSpec(tabWidth, MeasureSpec.EXACTLY), unspecified);
            height = Math.max(height, tab.getMeasuredHeight());
            width -= tabWidth;
            preferredWidth -= preferred;
        }
        return height;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        layoutRow(0, firstRowCount, 0, firstRowHeight, rtl);
        layoutRow(firstRowCount, tabs.size(), firstRowHeight, secondRowHeight, rtl);
    }

    private void layoutRow(int start, int end, int top, int height, boolean rtl) {
        int position = 0;
        boolean hasRowBelow = end < tabs.size();
        for (int i = start; i < end; i++) {
            MaterialButton tab = tabs.get(i);
            int width = tab.getMeasuredWidth();
            if (i > start) position -= strokeOverlap(tabs.get(i - 1), tab);
            int left = rtl ? getWidth() - position - width : position;
            applyRowCorners(tab, rtl ? i == end - 1 : i == start, rtl ? i == start : i == end - 1);
            tab.layout(left, top, left + width, top + height);
            int nextFocusDownId = nextFocusDownIds.get(tab.getId(), NO_ID);
            if (nextFocusDownId != NO_ID) tab.setNextFocusDownId(hasRowBelow ? NO_ID : nextFocusDownId);
            position += width;
        }
    }

    private void applyRowCorners(MaterialButton tab, boolean left, boolean right) {
        ShapeAppearanceModel original = getChildOriginalShapeAppearanceModel(indexOfChild(tab));
        ShapeAppearanceModel.Builder corners = original.toBuilder();
        if (!left) corners.setTopLeftCornerSize(0).setBottomLeftCornerSize(0);
        if (!right) corners.setTopRightCornerSize(0).setBottomRightCornerSize(0);
        tab.setShapeAppearanceModel(corners.build());
    }

    private static int strokeOverlap(MaterialButton first, MaterialButton second) {
        return Math.min(first.getStrokeWidth(), second.getStrokeWidth());
    }
}
