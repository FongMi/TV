package com.fongmi.android.tv;

import android.content.res.Resources;

import com.fongmi.android.tv.bean.Style;
import com.fongmi.android.tv.setting.PlayerSetting;
import com.fongmi.android.tv.utils.ResUtil;

public class Product {

    public static int getDeviceType() {
        return 0;
    }

    public static int getColumn() {
        return Math.abs(PlayerSetting.getSize() - 7);
    }

    public static int getColumn(Style style) {
        return style.isLand() ? getColumn() - 1 : getColumn();
    }

    public static int[] getSpec(Style style) {
        int column = getColumn(style);
        Resources res = App.get().getResources();
        int space = (int) (res.getDimension(R.dimen.vod_list_inset) * 2);
        space += (int) (res.getDimension(R.dimen.vod_list_spacing) * (column - 1));
        if (style.isOval()) space += (int) (res.getDimension(R.dimen.vod_oval_margin) * 2 * column);
        return getSpec(space, column, style);
    }

    public static int[] getSpec(int space, int column, Style style) {
        int base = ResUtil.getScreenWidth() - space;
        int width = base / column;
        int height = (int) (width / style.getRatio());
        return new int[]{width, height};
    }
}
