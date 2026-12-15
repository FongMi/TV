package com.fongmi.android.tv.player.track;

import android.content.Context;

import androidx.core.app.LocaleManagerCompat;
import androidx.core.os.LocaleListCompat;
import com.fongmi.android.tv.player.track.TrackLanguage;

import java.util.List;
import java.util.Locale;

public final class LangUtil {

    public static String getDeviceTranslationLanguage(Context context, List<String> supportedLanguages) {
        LocaleListCompat locales = LocaleManagerCompat.getSystemLocales(context);
        for (int i = 0; i < locales.size(); i++) {
            Locale locale = locales.get(i);
            String language = locale.getLanguage();
            if ("zh".equals(language)) language = TrackLanguage.isTraditionalChinese(locale) ? "zh-TW" : "zh-CN";
            if (supportedLanguages.contains(language)) return language;
        }
        return "en";
    }

    public static String[] getPreferredTextLanguages() {
        return TrackLanguage.getPreferredLanguages(Locale.getDefault());
    }
}
