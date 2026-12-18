package com.fongmi.android.tv.player.track;

import android.content.Context;

import androidx.core.app.LocaleManagerCompat;
import androidx.core.os.LocaleListCompat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class LangUtil {

    private static final int SCORE_EXACT = 4;
    private static final int SCORE_SUBTAG = 3;
    private static final int SCORE_PRIMARY = 2;
    private static final int SCORE_RELATED = 1;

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
        if (candidate.equals(preferred)) return SCORE_EXACT;
        Locale track = Locale.forLanguageTag(candidate);
        String preferredLanguage = locale.getLanguage();
        if (!preferredLanguage.equals(track.getLanguage())) return 0;
        if ("zh".equals(preferredLanguage)) return getChineseScore(locale, track, candidate);
        return isTagPrefix(preferred, candidate) || isTagPrefix(candidate, preferred) ? SCORE_SUBTAG : SCORE_PRIMARY;
    }

    private static int getChineseScore(Locale locale, Locale track, String candidate) {
        if ("zh".equals(candidate)) return SCORE_PRIMARY;
        return isTraditionalChinese(locale) == isTraditionalChinese(track) ? SCORE_SUBTAG : SCORE_RELATED;
    }

    private static boolean isTagPrefix(String tag, String prefix) {
        return tag.startsWith(prefix + "-");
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
