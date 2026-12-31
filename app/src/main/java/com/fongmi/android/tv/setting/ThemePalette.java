package com.fongmi.android.tv.setting;

import androidx.annotation.ColorInt;
import androidx.annotation.StringRes;
import androidx.annotation.StyleRes;

import com.fongmi.android.tv.R;

public enum ThemePalette {

    DEFAULT(R.string.theme_color_default, -1, 0),
    WALLPAPER(R.string.theme_color_wallpaper, 0, 0),
    YELLOW(R.string.theme_color_yellow, 0xFFF9A825, R.style.ThemeOverlay_TvAccent_Yellow),
    PURPLE(R.string.theme_color_purple, 0xFF6750A4, R.style.ThemeOverlay_TvAccent_Purple),
    INDIGO(R.string.theme_color_indigo, 0xFF3949AB, R.style.ThemeOverlay_TvAccent_Indigo),
    BLUE(R.string.theme_color_blue, 0xFF1E88E5, R.style.ThemeOverlay_TvAccent_Blue),
    CYAN(R.string.theme_color_cyan, 0xFF00ACC1, R.style.ThemeOverlay_TvAccent_Cyan),
    TEAL(R.string.theme_color_teal, 0xFF00897B, R.style.ThemeOverlay_TvAccent_Teal),
    GREEN(R.string.theme_color_green, 0xFF43A047, R.style.ThemeOverlay_TvAccent_Green),
    LIME(R.string.theme_color_lime, 0xFF7CB342, R.style.ThemeOverlay_TvAccent_Lime),
    ORANGE(R.string.theme_color_orange, 0xFFFB8C00, R.style.ThemeOverlay_TvAccent_Orange),
    RED(R.string.theme_color_red, 0xFFE53935, R.style.ThemeOverlay_TvAccent_Red),
    PINK(R.string.theme_color_pink, 0xFFD81B60, R.style.ThemeOverlay_TvAccent_Pink),
    VIOLET(R.string.theme_color_violet, 0xFF8E24AA, R.style.ThemeOverlay_TvAccent_Violet),
    BROWN(R.string.theme_color_brown, 0xFF6D4C41, R.style.ThemeOverlay_TvAccent_Brown);

    private final int label;
    private final int seed;
    private final int tvOverlay;

    ThemePalette(@StringRes int label, @ColorInt int seed, @StyleRes int tvOverlay) {
        this.label = label;
        this.seed = seed;
        this.tvOverlay = tvOverlay;
    }

    @StringRes
    public static int getLabel(@ColorInt int seed) {
        for (ThemePalette color : values()) if (color.seed == seed) return color.label;
        return R.string.setting_custom;
    }

    @StringRes
    public int getLabel() {
        return label;
    }

    @ColorInt
    public int getSeed() {
        return seed;
    }

    @StyleRes
    public int getTvOverlay() {
        return tvOverlay;
    }
}
