package com.fongmi.android.tv.setting;

import com.github.catvod.utils.Prefers;

public final class TvAccent {

    private static final String KEY = "tv_accent";

    private TvAccent() {
    }

    public static ThemePalette get() {
        String name = Prefers.getString(KEY);
        for (ThemePalette accent : ThemePalette.values()) if (accent != ThemePalette.WALLPAPER && accent.name().equals(name)) return accent;
        return ThemePalette.DEFAULT;
    }

    public static void save(ThemePalette accent) {
        Prefers.put(KEY, accent.name());
    }
}
