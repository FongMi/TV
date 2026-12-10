package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@FunctionalInterface
interface SubtitleTranslationProvider {

    String translate(String text, String language, TranslationCancellation cancellation) throws IOException;

    @Nullable
    default Service service() {
        return null;
    }

    default int batchSize() {
        return 1;
    }

    default boolean supportsDialogueContext() {
        return false;
    }

    default List<String> translateSegments(List<String> texts, String language, List<String> context, TranslationCancellation cancellation) throws IOException {
        List<String> results = new ArrayList<>(texts.size());
        for (String text : texts) results.add(translate(text, language, cancellation));
        return results;
    }

    final class ConfigurationException extends IOException {

        @Nullable final Service service;

        ConfigurationException() {
            this(null);
        }

        ConfigurationException(@Nullable Service service) {
            this.service = service;
        }
    }

    final class RateLimitedException extends IOException {

        final long retryDelayMs;
        final boolean requestAttempted;

        RateLimitedException() {
            this(-1, true);
        }

        RateLimitedException(long retryDelayMs, boolean requestAttempted) {
            this.retryDelayMs = retryDelayMs;
            this.requestAttempted = requestAttempted;
        }
    }
}
