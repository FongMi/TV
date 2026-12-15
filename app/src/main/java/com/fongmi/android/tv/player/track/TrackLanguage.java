/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.fongmi.android.tv.player.track;

import androidx.media3.common.util.UnstableApi;

import androidx.annotation.Nullable;
import com.google.common.collect.ImmutableSet;
import java.util.Locale;

/** Language preferences and script-aware matching for media tracks. */
@UnstableApi
public final class TrackLanguage {

  private static final String CHINESE = "zh";
  private static final String TRADITIONAL_CHINESE_SCRIPT = "Hant";
  private static final String SIMPLIFIED_CHINESE_SCRIPT = "Hans";

  private TrackLanguage() {}

  /** Returns the locale's language tags ordered from most to least specific. */
  public static String[] getPreferredLanguages(Locale locale) {
    String tag = locale.toLanguageTag();
    String language = locale.getLanguage();
    if (!CHINESE.equals(language)) {
      return ImmutableSet.of(tag, language).toArray(new String[0]);
    }
    String script = isTraditionalChinese(locale) ? "zh-Hant" : "zh-Hans";
    return (tag.equals(language)
            ? ImmutableSet.of(script, language)
            : ImmutableSet.of(tag, script, language))
        .toArray(new String[0]);
  }

  /** Returns a positive score for matching languages, with higher scores for closer matches. */
  public static int getMatchScore(Locale preference, @Nullable String trackLanguage) {
    String preferred = normalize(preference.toLanguageTag());
    String candidate = normalize(trackLanguage);
    if (candidate.isEmpty()) {
      return 0;
    }
    if (candidate.equals(preferred)) {
      return 4;
    }
    Locale trackLocale = Locale.forLanguageTag(candidate);
    String language = preference.getLanguage();
    if (!language.equals(trackLocale.getLanguage())) {
      return 0;
    }
    if (CHINESE.equals(language)) {
      return candidate.equals(CHINESE)
          ? 2
          : isTraditionalChinese(preference) == isTraditionalChinese(trackLocale) ? 3 : 1;
    }
    return preferred.startsWith(candidate + "-") || candidate.startsWith(preferred + "-") ? 3 : 2;
  }

  /** Returns whether a Chinese locale uses traditional characters. */
  public static boolean isTraditionalChinese(Locale locale) {
    if (!CHINESE.equals(locale.getLanguage())) {
      return false;
    }
    String script = locale.getScript();
    if (TRADITIONAL_CHINESE_SCRIPT.equalsIgnoreCase(script)) {
      return true;
    }
    if (SIMPLIFIED_CHINESE_SCRIPT.equalsIgnoreCase(script)) {
      return false;
    }
    String region = locale.getCountry();
    return "TW".equalsIgnoreCase(region)
        || "HK".equalsIgnoreCase(region)
        || "MO".equalsIgnoreCase(region);
  }

  private static String normalize(@Nullable String language) {
    return language == null ? "" : language.trim().replace('_', '-').toLowerCase(Locale.ROOT);
  }
}
