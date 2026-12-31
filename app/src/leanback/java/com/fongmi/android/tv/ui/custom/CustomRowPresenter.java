package com.fongmi.android.tv.ui.custom;

import android.annotation.SuppressLint;

import androidx.annotation.DimenRes;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.RowPresenter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

public class CustomRowPresenter extends ListRowPresenter {

    private final int spacingRes;
    private final int strategy;
    private RecyclerView.RecycledViewPool recycledViewPool;
    private ArrayList<Presenter> presenterMapper;

    @SuppressLint("RestrictedApi")
    public CustomRowPresenter(@DimenRes int spacingRes) {
        this(spacingRes, FocusHighlight.ZOOM_FACTOR_SMALL, HorizontalGridView.FOCUS_SCROLL_ITEM);
    }

    public CustomRowPresenter(@DimenRes int spacingRes, int focusZoomFactor, int strategy) {
        super(focusZoomFactor);
        this.spacingRes = spacingRes;
        this.strategy = strategy;
        setShadowEnabled(false);
        setSelectEffectEnabled(false);
        setKeepChildForeground(false);
    }

    @Override
    @SuppressLint("RestrictedApi")
    protected void initializeRowViewHolder(RowPresenter.ViewHolder holder) {
        super.initializeRowViewHolder(holder);
        ViewHolder vh = (ViewHolder) holder;
        HorizontalGridView grid = vh.getGridView();
        grid.setFocusScrollStrategy(strategy);
        grid.setHorizontalSpacing(grid.getResources().getDimensionPixelSize(spacingRes));
        if (recycledViewPool == null) recycledViewPool = grid.getRecycledViewPool();
        else grid.setRecycledViewPool(recycledViewPool);
        ItemBridgeAdapter adapter = vh.getBridgeAdapter();
        if (presenterMapper == null) presenterMapper = adapter.getPresenterMapper();
        else adapter.setPresenterMapper(presenterMapper);
    }
}
