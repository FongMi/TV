package com.fongmi.android.tv.ui.custom;

import android.graphics.Rect;
import android.view.View;

import androidx.annotation.DimenRes;
import androidx.annotation.NonNull;
import androidx.annotation.Px;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class SpaceItemDecoration extends RecyclerView.ItemDecoration {

    private final int spacing;

    public SpaceItemDecoration(View list, @DimenRes int spacingRes) {
        this(list.getResources().getDimensionPixelSize(spacingRes));
    }

    public SpaceItemDecoration(@Px int spacing) {
        this.spacing = spacing;
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int position = parent.getChildAdapterPosition(view);
        RecyclerView.LayoutManager layout = parent.getLayoutManager();
        if (position == RecyclerView.NO_POSITION) {
            outRect.setEmpty();
        } else if (layout.canScrollHorizontally()) {
            int left = position == 0 ? 0 : spacing / 2;
            int right = position == parent.getAdapter().getItemCount() - 1 ? 0 : spacing / 2;
            outRect.set(left, 0, right, 0);
        } else {
            int spanCount = layout instanceof GridLayoutManager grid ? grid.getSpanCount() : 1;
            int column = position % spanCount;
            int left = column * spacing / spanCount;
            int right = spacing - (column + 1) * spacing / spanCount;
            outRect.set(left, position < spanCount ? 0 : spacing, right, 0);
        }
    }
}
