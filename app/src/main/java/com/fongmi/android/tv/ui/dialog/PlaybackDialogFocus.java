package com.fongmi.android.tv.ui.dialog;

import android.view.View;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import androidx.annotation.IdRes;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.utils.Util;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.ChipGroup;

import java.util.List;

public final class PlaybackDialogFocus {

    private PlaybackDialogFocus() {
    }

    static void selectFirstTab(View root, MaterialButtonToggleGroup group, MaterialButton tab) {
        group.check(tab.getId());
        request(root, tab);
    }

    static void request(View root, View target) {
        if (Util.isLeanback()) root.post(target::requestFocus);
    }

    static void selectRow(RecyclerView recycler, int position) {
        selectRow(recycler, position, View.NO_ID);
    }

    static void selectRow(RecyclerView recycler, int position, @IdRes int focusId) {
        RecyclerView.LayoutManager layout = recycler.getLayoutManager();
        RecyclerView.Adapter<?> adapter = recycler.getAdapter();
        if (layout == null || adapter == null || position < 0 || position >= adapter.getItemCount()) return;
        layout.scrollToPosition(position);
        if (Util.isLeanback()) OneShotPreDrawListener.add(recycler, () -> focusRow(recycler, adapter, position, focusId));
    }

    private static void focusRow(RecyclerView recycler, RecyclerView.Adapter<?> adapter, int position, @IdRes int focusId) {
        if (recycler.getAdapter() != adapter) return;
        RecyclerView.ViewHolder holder = recycler.findViewHolderForAdapterPosition(position);
        if (holder == null) return;
        View target = focusId == View.NO_ID ? holder.itemView : holder.itemView.findViewById(focusId);
        if (target != null) target.requestFocus();
    }

    static void preferCheckedChips(View root) {
        if (Util.isLeanback()) new CheckedChipFocus(root).start();
    }

    public static int getSingleCheckedChipId(ChipGroup group) {
        if (group.isSingleSelection()) return group.getCheckedChipId();
        List<Integer> checked = group.getCheckedChipIds();
        return checked.size() == 1 ? checked.get(0) : View.NO_ID;
    }

    private static final class CheckedChipFocus implements ViewTreeObserver.OnGlobalFocusChangeListener, View.OnAttachStateChangeListener {

        private final View root;
        private ViewTreeObserver observer;

        private CheckedChipFocus(View root) {
            this.root = root;
        }

        private void start() {
            root.addOnAttachStateChangeListener(this);
            if (root.isAttachedToWindow()) register();
        }

        private void register() {
            observer = root.getViewTreeObserver();
            observer.addOnGlobalFocusChangeListener(this);
        }

        private void unregister() {
            if (observer != null && observer.isAlive()) observer.removeOnGlobalFocusChangeListener(this);
            observer = null;
        }

        @Override
        public void onGlobalFocusChanged(View oldFocus, View newFocus) {
            ChipGroup group = findChipGroup(newFocus);
            if (group == null || group == findChipGroup(oldFocus)) return;
            View checked = group.findViewById(getSingleCheckedChipId(group));
            if (checked == null || checked == newFocus || !checked.isFocusable()) return;
            if (checked.isShown() && checked.isEnabled()) checked.requestFocus();
        }

        private ChipGroup findChipGroup(View view) {
            View current = view;
            while (current != null && current != root) {
                if (current instanceof ChipGroup group) return group;
                ViewParent parent = current.getParent();
                current = parent instanceof View ? (View) parent : null;
            }
            return null;
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            register();
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            unregister();
            root.removeOnAttachStateChangeListener(this);
        }
    }
}
