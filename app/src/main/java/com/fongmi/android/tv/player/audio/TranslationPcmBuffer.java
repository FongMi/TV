package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;

import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.LongConsumer;

public final class TranslationPcmBuffer {

    public record Chunk(byte[] pcm, long startUs, long endUs) {
    }

    private static final int CAPACITY = 128;
    private static final int CHUNK_MS = 40;

    public final Object token;
    private final AtomicReferenceArray<Chunk> chunks = new AtomicReferenceArray<>(CAPACITY);
    private final AtomicReference<LongConsumer> inputListener = new AtomicReference<>();
    private int writeIndex;
    private int readIndex;
    private volatile boolean overflowed;

    public TranslationPcmBuffer(Object token) {
        this.token = token;
    }

    public void offer(ByteBuffer input, long frames, AudioFormat format, long offsetUs) {
        long startUs = positionUs(format, offsetUs, frames);
        long endUs = positionUs(format, offsetUs, frames + input.remaining() / format.bytesPerFrame);
        offerTimed(input, format, startUs, endUs);
    }

    public void offerTimed(ByteBuffer input, AudioFormat format, long startUs, long endUs) {
        if (overflowed) return;
        int length = input.remaining();
        if (length % format.bytesPerFrame != 0) {
            overflowed = true;
            notifyInput(C.TIME_UNSET);
            return;
        }
        if (length == 0) return;
        ByteBuffer source = input.duplicate();
        int limit = Math.max(1, format.sampleRate * CHUNK_MS / 1000) * format.bytesPerFrame;
        long durationUs = endUs - startUs;
        long chunkStartUs = startUs;
        long firstEndUs = C.TIME_UNSET;
        while (source.hasRemaining() && !overflowed) {
            int size = Math.min(source.remaining(), limit);
            if (chunks.get(writeIndex) != null) {
                overflowed = true;
            } else {
                byte[] pcm = new byte[size];
                source.get(pcm);
                long chunkEndUs = startUs + (long) (length - source.remaining()) * durationUs / length;
                if (firstEndUs == C.TIME_UNSET) firstEndUs = chunkEndUs;
                chunks.set(writeIndex, new Chunk(pcm, chunkStartUs, chunkEndUs));
                writeIndex = (writeIndex + 1) % CAPACITY;
                chunkStartUs = chunkEndUs;
            }
        }
        notifyInput(firstEndUs);
    }

    void setInputListener(LongConsumer listener) {
        inputListener.set(listener);
    }

    void clearInputListener(LongConsumer listener) {
        inputListener.compareAndSet(listener, null);
    }

    private void notifyInput(long firstEndUs) {
        LongConsumer listener = inputListener.get();
        if (listener != null) listener.accept(firstEndUs);
    }

    public boolean hasOverflowed() {
        return overflowed;
    }

    @Nullable
    public Chunk peek() {
        return chunks.get(readIndex);
    }

    public void remove() {
        chunks.set(readIndex, null);
        readIndex = (readIndex + 1) % CAPACITY;
    }

    private static long positionUs(AudioFormat format, long offsetUs, long frames) {
        return offsetUs + frames * C.MICROS_PER_SECOND / format.sampleRate;
    }
}
