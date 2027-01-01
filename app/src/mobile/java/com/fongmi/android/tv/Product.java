package com.fongmi.android.tv;

import android.content.Context;
import android.content.res.Resources;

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
        updateGrid(recycler, style, false, setSize);
    }

    public static void updateVodGrid(RecyclerView recycler, Style style, Consumer<int[]> setSize) {
        updateGrid(recycler, style, true, setSize);
    }

    private static void updateGrid(RecyclerView recycler, Style style, boolean vod, Consumer<int[]> setSize) {
        if (!(recycler.getLayoutManager() instanceof GridLayoutManager grid)) return;
        Context context = recycler.getContext();
        Resources res = recycler.getResources();
        int width = recycler.getWidth();
        if (width == 0) width = ResUtil.dp2px(context, res.getConfiguration().screenWidthDp);
        boolean tablet = vod && ResUtil.isPad(context) && width >= ResUtil.dp2px(context, 600);
        width -= recycler.getPaddingLeft() + recycler.getPaddingRight();
        float margin = res.getDimension(R.dimen.vod_item_margin);
        if (style.isOval()) margin += res.getDimension(R.dimen.vod_oval_margin);
        int space = (int) (margin * 2);
        int columns = getColumn(context, width, space, style, tablet);
        grid.setSpanCount(columns);
        int posterWidth = Math.max(1, width / columns - space);
        setSize.accept(new int[]{posterWidth, Math.max(1, (int) (posterWidth / style.getRatio()))});
    }

    private static int getColumn(Context context, int width, int space, Style style, boolean tablet) {
        int size = PlayerSetting.getSize();
        int count;
        if (tablet) {
            count = (ResUtil.isLand(context) ? 8 : 6) - size;
        } else {
            int extraWidth = Math.max(0, width - ResUtil.dp2px(context, 800));
            count = (width - extraWidth * size / 4) / ResUtil.dp2px(context, 112) + 2 - size;
        }
        if (style.isLand()) count--;
        return Math.clamp(count, 1, Math.max(1, width / (space + ResUtil.dp2px(context, 36))));
    }
}
