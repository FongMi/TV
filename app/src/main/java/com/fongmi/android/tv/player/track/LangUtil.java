package com.fongmi.android.tv.player.track;

import android.content.Context;

import androidx.core.app.LocaleManagerCompat;
import androidx.core.os.LocaleListCompat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class LangUtil {

    public static String getDeviceTranslationLanguage(Context context, List<String> supportedLanguages) {
        LocaleListCompat locales = LocaleManagerCompat.getSystemLocales(context);
        for (int i = 0; i < locales.size(); i++) {
            Locale locale = locales.get(i);
            String language = locale.getLanguage();
            if ("zh".equals(language)) language = isTraditionalChinese(locale) ? "zh-TW" : "zh-CN";
            if (supportedLanguages.contains(language)) return language;
        }
        return "en";
    }

    public static String[] getPreferredTextLanguages() {
        Locale locale = Locale.getDefault();
        String tag = locale.toLanguageTag();
        String language = locale.getLanguage();
        LinkedHashSet<String> languages = new LinkedHashSet<>();
        if (!tag.equals(language)) languages.add(tag);
        if ("zh".equals(language)) languages.add(isTraditionalChinese(locale) ? "zh-Hant" : "zh-Hans");
        languages.add(language);
        return languages.toArray(new String[0]);
    }

    public static int getMatchScore(Locale locale, String language) {
        String candidate = normalize(language);
        if (candidate.isEmpty()) return 0;
        String preferred = normalize(locale.toLanguageTag());
        if (candidate.equals(preferred)) return 4;
        Locale track = Locale.forLanguageTag(candidate);
        if (!locale.getLanguage().equals(track.getLanguage())) return 0;
        if (!"zh".equals(locale.getLanguage())) return preferred.startsWith(candidate + "-") || candidate.startsWith(preferred + "-") ? 3 : 2;
        if ("zh".equals(candidate)) return 2;
        return isTraditionalChinese(locale) == isTraditionalChinese(track) ? 3 : 1;
    }

    private static boolean isTraditionalChinese(Locale locale) {
        if ("Hant".equalsIgnoreCase(locale.getScript())) return true;
        if ("Hans".equalsIgnoreCase(locale.getScript())) return false;
        String region = locale.getCountry();
        return "TW".equalsIgnoreCase(region) || "HK".equalsIgnoreCase(region) || "MO".equalsIgnoreCase(region);
    }

    private static String normalize(String language) {
        return language == null ? "" : language.trim().replace('_', '-').toLowerCase(Locale.ROOT);
    }
}
