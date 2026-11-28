package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;

import java.io.IOException;

@FunctionalInterface
interface SubtitleTranslationProvider {

    String translate(String text, String language, TranslationCancellation cancellation) throws IOException;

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
    }
}
