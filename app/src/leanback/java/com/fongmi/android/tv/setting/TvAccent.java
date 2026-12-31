package com.fongmi.android.tv.setting;

import android.content.res.Resources;

import com.fongmi.android.tv.R;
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

    public static Resources.Theme createTheme(Resources resources, ThemePalette accent) {
        Resources.Theme theme = resources.newTheme();
        theme.applyStyle(R.style.Theme_App, true);
        if (accent.getTvOverlay() != 0) theme.applyStyle(accent.getTvOverlay(), true);
        return theme;
    }
}
