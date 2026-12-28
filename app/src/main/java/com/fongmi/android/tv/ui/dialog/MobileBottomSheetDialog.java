package com.fongmi.android.tv.ui.dialog;

import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.coordinatorlayout.widget.CoordinatorLayout;

import com.fongmi.android.tv.utils.ResUtil;
import com.google.android.material.bottomsheet.BottomSheetDialog;

final class MobileBottomSheetDialog extends BottomSheetDialog {

    private static final int TOP_DRAG_HEIGHT_DP = 24;
    private static final String HEADER_TAG = "bottom_sheet_header";

    private final int topDragHeight;
    private final int touchSlop;
    private final int[] location = new int[2];
    private final Rect visibleHeader = new Rect();
    private View content;
    private FrameLayout sheet;
    private CoordinatorLayout coordinator;
    private float downX;
    private float downY;
    private boolean canStartDrag;
    private boolean dragging;

    MobileBottomSheetDialog(Context context, int theme) {
        super(context, theme);
        topDragHeight = ResUtil.dp2px(getContext(), TOP_DRAG_HEIGHT_DP);
        touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    }

    @Override
    public void setContentView(@NonNull View view) {
        super.setContentView(view);
        content = view;
        sheet = findViewById(com.google.android.material.R.id.design_bottom_sheet);
        coordinator = (CoordinatorLayout) sheet.getParent();
        getBehavior().setDraggable(false);
    }

    @Override
    public boolean dispatchTouchEvent(@NonNull MotionEvent event) {
        int action = event.getActionMasked();
        if (dragging) return dispatchDrag(event);
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX();
            downY = event.getRawY();
            canStartDrag = isInDragArea(downX, downY);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (tryStartDrag(event)) return dispatchDrag(event);
        } else {
            canStartDrag = false;
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean tryStartDrag(MotionEvent event) {
        if (!canStartDrag) return false;
        float dx = Math.abs(event.getRawX() - downX);
        float dy = Math.abs(event.getRawY() - downY);
        if (Math.max(dx, dy) <= touchSlop) return false;
        canStartDrag = false;
        if (dy <= dx || !getBehavior().isHideable()) return false;
        startDrag(event);
        return true;
    }

    private boolean isInDragArea(float x, float y) {
        if (sheet == null || !getBehavior().isHideable()) return false;
        sheet.getLocationOnScreen(location);
        if (x < location[0] || x >= location[0] + sheet.getWidth() || y < location[1] || y >= location[1] + sheet.getHeight()) return false;
        View header = findHeader(content);
        if (header == null) return y < location[1] + topDragHeight && !content.canScrollVertically(-1);
        if (!header.getLocalVisibleRect(visibleHeader)) return false;
        header.getLocationOnScreen(location);
        return y < location[1] + visibleHeader.bottom;
    }

    private View findHeader(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (HEADER_TAG.equals(view.getTag())) return view;
        if (!(view instanceof ViewGroup group)) return null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View header = findHeader(group.getChildAt(i));
            if (header != null) return header;
        }
        return null;
    }

    private void startDrag(MotionEvent event) {
        MotionEvent cancel = MotionEvent.obtainNoHistory(event);
        try {
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
        } finally {
            cancel.recycle();
        }
        getBehavior().setDraggable(true);
        MotionEvent down = MotionEvent.obtainNoHistory(event);
        try {
            coordinator.getLocationOnScreen(location);
            down.setLocation(downX - location[0], downY - location[1]);
            down.setAction(MotionEvent.ACTION_DOWN);
            getBehavior().onInterceptTouchEvent(coordinator, sheet, down);
            getBehavior().onTouchEvent(coordinator, sheet, down);
            dragging = true;
        } finally {
            down.recycle();
        }
    }

    private boolean dispatchDrag(MotionEvent event) {
        MotionEvent touch = MotionEvent.obtainNoHistory(event);
        try {
            coordinator.getLocationOnScreen(location);
            touch.setLocation(event.getRawX() - location[0], event.getRawY() - location[1]);
            if (touch.getPointerCount() > 1) touch.setAction(MotionEvent.ACTION_CANCEL);
            getBehavior().onTouchEvent(coordinator, sheet, touch);
            int action = touch.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                getBehavior().setDraggable(false);
            }
        } finally {
            touch.recycle();
        }
        return true;
    }
}
