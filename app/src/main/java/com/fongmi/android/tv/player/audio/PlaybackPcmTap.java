package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.PlaybackPcmCapture;

import java.nio.ByteBuffer;

public final class PlaybackPcmTap implements AudioPcmSource {

    private final PlaybackPcmCapture capture;
    @Nullable private Capture active;

    public PlaybackPcmTap(PlaybackPcmCapture capture) {
        this.capture = capture;
    }

    @Override
    public boolean capture(@Nullable Object token) {
        active = null;
        if (token == null) return capture.setListener(null);
        Capture next = new Capture(token);
        if (!capture.setListener(next::onPcm)) return false;
        active = next;
        return true;
    }

    @Override
    public void drain(Runnable onDrained) {
        capture.drain(onDrained);
    }

    @Nullable
    @Override
    public Stream stream() {
        if (active == null) return null;
        PlaybackPcmCapture.Stream current = capture.getStream();
        BufferedStream snapshot = active.buffered;
        return snapshot != null && snapshot.source() == current ? snapshot : null;
    }

    private static final class Capture {

        private final Object token;
        @Nullable private volatile BufferedStream buffered;

        private Capture(Object token) {
            this.token = token;
        }

        private void onPcm(PlaybackPcmCapture.Stream stream, ByteBuffer pcm, long startUs, long endUs) {
            BufferedStream target = buffered;
            if (target != null && target.source() == stream) {
                target.queue().offerTimed(pcm, stream.format, startUs, endUs);
                return;
            }
            var queue = new TranslationPcmBuffer(token);
            queue.offerTimed(pcm, stream.format, startUs, endUs);
            buffered = new BufferedStream(stream, queue);
        }
    }

    private record BufferedStream(PlaybackPcmCapture.Stream source, TranslationPcmBuffer queue) implements Stream {

        @Override
        public AudioFormat format() {
            return source.format;
        }

        @Override
        public Object generation() {
            return source.generation;
        }

        @Nullable
        @Override
        public Object periodUid() {
            return source.periodUid;
        }
    }
}
