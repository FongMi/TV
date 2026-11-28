package com.fongmi.android.tv.player.exo;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;

import com.fongmi.android.tv.player.audio.AudioPcmSource;
import com.fongmi.android.tv.player.audio.TranslationPcmBuffer;

import java.nio.ByteBuffer;

final class PcmSubtitleTap implements AudioProcessor, AudioPcmSource {

    private final AudioProcessor audioEffect;
    private AudioFormat pendingFormat = AudioFormat.NOT_SET;
    private long frames;
    @Nullable private volatile Object captureToken;
    @Nullable private volatile Stream stream;

    PcmSubtitleTap(AudioProcessor audioEffect) {
        this.audioEffect = audioEffect;
    }

    @Override
    public boolean capture(@Nullable Object token) {
        captureToken = token;
        return true;
    }

    @Nullable
    @Override
    public Stream stream() {
        return stream;
    }

    @Override
    public AudioFormat configure(AudioFormat inputAudioFormat) throws UnhandledAudioFormatException {
        AudioFormat output = audioEffect.configure(inputAudioFormat);
        pendingFormat = inputAudioFormat;
        return output;
    }

    @Override
    public void flush(StreamMetadata metadata) {
        audioEffect.flush(metadata);
        frames = 0;
        stream = pendingFormat.encoding == C.ENCODING_PCM_16BIT && pendingFormat.bytesPerFrame > 0 && pendingFormat.sampleRate > 0 ? new Stream(pendingFormat, metadata) : null;
    }

    @Override
    public void queueInput(ByteBuffer input) {
        Stream current = stream;
        if (current != null) {
            Object token = captureToken;
            if (token != null) current.capture(token, input, frames);
            frames += input.remaining() / current.format.bytesPerFrame;
        }
        audioEffect.queueInput(input);
    }

    @Override
    public boolean isActive() {
        return audioEffect.isActive();
    }

    @Override
    public void queueEndOfStream() {
        audioEffect.queueEndOfStream();
    }

    @Override
    public ByteBuffer getOutput() {
        return audioEffect.getOutput();
    }

    @Override
    public boolean isEnded() {
        return audioEffect.isEnded();
    }

    @Override
    public void reset() {
        audioEffect.reset();
        pendingFormat = AudioFormat.NOT_SET;
        stream = null;
    }

    static final class Stream implements AudioPcmSource.Stream {

        final AudioFormat format;
        final StreamMetadata metadata;
        @Nullable volatile TranslationPcmBuffer queue;

        Stream(AudioFormat format, StreamMetadata metadata) {
            this.format = format;
            this.metadata = metadata;
        }

        @Override
        public AudioFormat format() {
            return format;
        }

        @Nullable
        @Override
        public Object periodUid() {
            return metadata.periodUid;
        }

        @Nullable
        @Override
        public TranslationPcmBuffer queue() {
            return queue;
        }

        private void capture(Object token, ByteBuffer input, long frames) {
            int bytesPerFrame = format.bytesPerFrame;
            if (!input.hasRemaining() || input.remaining() % bytesPerFrame != 0) return;
            TranslationPcmBuffer target = queue;
            if (target == null || target.token != token) {
                target = new TranslationPcmBuffer(token);
                queue = target;
            }
            target.offer(input, frames, format, metadata.positionOffsetUs);
        }
    }
}
