package com.fongmi.android.tv.ui.custom;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRow;
import androidx.leanback.widget.ListRowPresenter;

import com.fongmi.android.tv.bean.Vod;

import java.util.function.BooleanSupplier;

public final class VodFocus {

    private final BooleanSupplier canRestore;
    private OneShotPreDrawListener listener;
    private Bundle pending;

    public VodFocus(BooleanSupplier canRestore) {
        this.canRestore = canRestore;
    }

    public void set(@Nullable Bundle state) {
        release();
        pending = state;
    }

    @Nullable
    public Bundle save(CustomVerticalGridView recycler, int page) {
        Vod item = selected(recycler);
        if (item == null || item.getId().isEmpty()) return canRestore.getAsBoolean() ? pending : null;
        Bundle state = new Bundle();
        state.putString("id", item.getId());
        state.putString("site", item.getSiteKey());
        state.putBoolean("header", recycler.isHeaderVisible());
        state.putInt("page", page);
        return state;
    }

    @Nullable
    private Vod selected(CustomVerticalGridView recycler) {
        if (!recycler.hasFocus()) return null;
        var holder = recycler.findViewHolderForAdapterPosition(recycler.getSelectedPosition());
        if (!(holder instanceof ItemBridgeAdapter.ViewHolder bridge)) return null;
        Object item = bridge.getItem();
        if (bridge.getPresenter() instanceof ListRowPresenter presenter) item = presenter.getRowViewHolder(bridge.getViewHolder()).getSelectedItem();
        return item instanceof Vod vod ? vod : null;
    }

    private boolean matches(Object item) {
        return item instanceof Vod vod && vod.getId().equals(pending.getString("id")) && vod.getSiteKey().equals(pending.getString("site"));
    }

    public boolean restore(CustomVerticalGridView recycler, ArrayObjectAdapter adapter, int page, CustomScroller scroller) {
        if (pending == null || listener != null || !canRestore.getAsBoolean()) return false;
        boolean hasMorePages = page < pending.getInt("page") && !scroller.isDisable();
        int rows = hasMorePages ? adapter.size() - 1 : adapter.size();
        for (int row = 0; row < rows; row++) {
            Object item = adapter.get(row);
            int column = item instanceof ListRow list ? findColumn(list) : -1;
            if (column < 0 && !matches(item)) continue;
            select(recycler, row, column);
            return true;
        }
        if (hasMorePages) scroller.checkMore();
        return false;
    }

    private int findColumn(ListRow row) {
        var items = row.getAdapter();
        for (int i = 0; i < items.size(); i++) if (matches(items.get(i))) return i;
        return -1;
    }

    private void select(CustomVerticalGridView recycler, int row, int column) {
        if (row > 0 && !pending.getBoolean("header")) recycler.hideHeader();
        recycler.setSelectedPosition(row);
        listener = OneShotPreDrawListener.add(recycler, () -> focus(recycler, row, column));
    }

    private void focus(CustomVerticalGridView recycler, int row, int column) {
        listener = null;
        if (!canRestore.getAsBoolean()) return;
        pending = null;
        var holder = recycler.findViewHolderForAdapterPosition(row);
        if (!(holder instanceof ItemBridgeAdapter.ViewHolder bridge)) return;
        if (column >= 0 && bridge.getPresenter() instanceof ListRowPresenter presenter) {
            var list = (ListRowPresenter.ViewHolder) presenter.getRowViewHolder(bridge.getViewHolder());
            var item = list.getItemViewHolder(column);
            if (item != null) item.view.requestFocus();
        } else {
            bridge.itemView.requestFocus();
        }
    }

    public void endPaging() {
        if (pending != null) pending.putInt("page", 0);
    }

    public void release() {
        if (listener != null) listener.removeListener();
        listener = null;
    }
}
