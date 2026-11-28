package com.fongmi.android.tv.player.subtitle;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.subtitle.SubtitleTranslationProbe.Result;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

public final class TimedAudioTranslationProbe {

    private final TranslationCancellation cancellation = new TranslationCancellation();

    public Result run(Config config, byte[] sample, int sampleRate) {
        long start = System.nanoTime();
        File audio = null;
        try {
            cancellation.check();
            if (config.validate() != null) return new Result(null, R.string.content_translation_check_settings, 0);
            audio = File.createTempFile("audio-probe-", ".wav", App.get().getCacheDir());
            Files.write(audio.toPath(), wave(sample, sampleRate));
            long durationMs = sample.length * 1_000L / (sampleRate * 2L);
            var translated = new AudioWindowTranslation(config, null).translate(audio, 0, durationMs, "zh-TW", List.of(), cancellation);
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

    private static byte[] wave(byte[] sample, int rate) {
        ByteBuffer output = ByteBuffer.allocate(44 + sample.length).order(ByteOrder.LITTLE_ENDIAN);
        output.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + sample.length);
        output.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1);
        output.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        output.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(sample.length).put(sample);
        return output.array();
    }
}
