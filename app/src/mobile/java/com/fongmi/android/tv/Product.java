package com.fongmi.android.tv;

import android.content.Context;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.function.Consumer;

public class Product {

    public static int getDeviceType() {
        return 1;
    }

    public static void updateGrid(RecyclerView recycler, Style style, Consumer<int[]> setSize) {
        if (!(recycler.getLayoutManager() instanceof GridLayoutManager grid)) return;
        Context context = recycler.getContext();
        int width = recycler.getWidth();
        if (width == 0) width = ResUtil.dp2px(context, context.getResources().getConfiguration().screenWidthDp);
        width -= recycler.getPaddingLeft() + recycler.getPaddingRight();
        int space = ResUtil.dp2px(context, style.isOval() ? 32 : 16);
        int columns = getColumn(context, width, space, style);
        grid.setSpanCount(columns);
        int posterWidth = Math.max(1, width / columns - space);
        setSize.accept(new int[]{posterWidth, Math.max(1, (int) (posterWidth / style.getRatio()))});
    }

    private static int getColumn(Context context, int width, int space, Style style) {
        int size = PlayerSetting.getSize();
        int extraWidth = Math.max(0, width - ResUtil.dp2px(context, 800));
        int count = (width - extraWidth * size / 4) / ResUtil.dp2px(context, 112) + 2 - size;
        if (style.isLand()) count--;
        return Math.clamp(count, 1, Math.max(1, width / (space + ResUtil.dp2px(context, 36))));
    }
}
