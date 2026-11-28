package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;

public interface AudioPcmSource {

    interface Stream {
        AudioFormat format();

        default Object generation() {
            return this;
        }

        @Nullable
        Object periodUid();

        @Nullable
        TranslationPcmBuffer queue();
    }

    boolean capture(@Nullable Object token);

    default void drain(Runnable onDrained) {
        onDrained.run();
    }

    default boolean restartCaptureOnTrackChange() {
        return false;
    }

    @Nullable
    Stream stream();
}
