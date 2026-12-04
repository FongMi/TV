package com.fongmi.android.tv.player.subtitle;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslationProbe.Result;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;

public final class TimedAudioTranslationProbe {

    private final TranslationCancellation cancellation = new TranslationCancellation();

    public Result run(Config config, String sourceLanguage, String targetLanguage, byte[] sample, int sampleRate) {
        long start = System.nanoTime();
        File audio = null;
        try {
            cancellation.check();
            if (config.validate() != null) return new Result(null, R.string.content_translation_check_settings, 0);
            audio = File.createTempFile("audio-probe-", ".wav", App.get().getCacheDir());
            SpeechAudioFile.write(audio, ByteBuffer.wrap(sample), sampleRate, 1);
            long durationMs = sample.length * 1_000L / (sampleRate * 2L);
            var translator = new AudioWindowTranslation(config, null, sourceLanguage);
            var source = translator.transcribe(audio, 0, durationMs, null, cancellation, false, null);
            var translated = translator.translate(source, targetLanguage, List.of(), cancellation);
            cancellation.check();
            String text = String.join(" ", translated.stream().map(AudioWindowTranslation.Caption::text).toList());
            return text.isBlank() ? new Result(null, R.string.audio_translation_test_no_result, 0) : new Result(text, 0, System.nanoTime() - start);
        } catch (IOException | RuntimeException error) {
            return new Result(null, SubtitleTranslationServices.errorMessage(error), 0);
        } finally {
            if (audio != null) audio.delete();
        }
    }

    public void cancel() {
        cancellation.cancel();
    }
}
