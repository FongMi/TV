package com.fongmi.android.tv.ui.custom;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

public final class DialogRowLayoutManager extends LinearLayoutManager {

    private final View focusAbove;

    public DialogRowLayoutManager(Context context) {
        this(context, null);
    }

    public DialogRowLayoutManager(Context context, @Nullable View focusAbove) {
        super(context);
        this.focusAbove = focusAbove;
    }

    @Override
    public View onInterceptFocusSearch(@NonNull View focused, int direction) {
        return isVertical(direction) ? findVerticalTarget(focused, direction) : null;
    }

    @Override
    public boolean onAddFocusables(@NonNull RecyclerView recycler, @NonNull ArrayList<View> views, int direction, int focusableMode) {
        View focused = recycler.findFocus();
        if (!isVertical(direction) || focused == null || findContainingItemView(focused) == null) return false;
        View target = findVerticalTarget(focused, direction);
        if (target != null && target != focused && target != focusAbove) target.addFocusables(views, direction, focusableMode);
        return true;
    }

    @Override
    public View onFocusSearchFailed(@NonNull View focused, int direction, @NonNull RecyclerView.Recycler recycler, @NonNull RecyclerView.State state) {
        View target = super.onFocusSearchFailed(focused, direction, recycler, state);
        return isVertical(direction) ? findVerticalTarget(focused, direction) : target;
    }

    private View findVerticalTarget(View focused, int direction) {
        View row = findContainingItemView(focused);
        if (row == null) return null;
        int position = getPosition(row);
        if (position == RecyclerView.NO_POSITION) return null;
        int nextPosition = position + (direction == View.FOCUS_DOWN ? 1 : -1);
        if (nextPosition < 0) return canFocus(focusAbove) ? focusAbove : focused;
        if (nextPosition >= getItemCount()) return focused;
        View next = findViewByPosition(nextPosition);
        if (next == null) return null;
        View target = next.findViewById(focused.getId());
        return canFocus(target) ? target : focused;
    }

    private static boolean canFocus(@Nullable View view) {
        return view != null && view.isShown() && view.isEnabled() && view.isFocusable();
    }

    private static boolean isVertical(int direction) {
        return direction == View.FOCUS_UP || direction == View.FOCUS_DOWN;
    }
}
