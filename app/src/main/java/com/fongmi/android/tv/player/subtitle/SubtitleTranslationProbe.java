package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;

import java.io.IOException;

public final class SubtitleTranslationProbe {

    private final TranslationCancellation cancellation = new TranslationCancellation();

    public record Result(@Nullable String translation, @StringRes int error, long elapsedNanos) {
    }

    public static String sample(String language) {
        return language.equals("en") ? "早安。請把門關上。" : "Good morning. Please close the door.";
    }

    public Result run(Config config, String language) {
        try {
            cancellation.check();
            SubtitleTranslationServices.Selection selection = SubtitleTranslationServices.select(config);
            if (selection == null) return new Result(null, R.string.content_translation_check_settings, 0);
            long startNanos = System.nanoTime();
            String translation = selection.provider().translate(sample(language), language, cancellation);
            cancellation.check();
            return new Result(translation, 0, System.nanoTime() - startNanos);
        } catch (IOException | RuntimeException e) {
            return new Result(null, SubtitleTranslationServices.errorMessage(e), 0);
        }
    }

    public void cancel() {
        cancellation.cancel();
    }
}
