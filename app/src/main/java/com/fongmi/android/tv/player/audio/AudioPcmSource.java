package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;

public interface AudioPcmSource {

    interface Stream {
        AudioFormat format();

        Object generation();

        @Nullable
        Object periodUid();

        TranslationPcmBuffer queue();
    }

    boolean capture(@Nullable Object token);

    void drain(Runnable onDrained);

    @Nullable
    Stream stream();
}
