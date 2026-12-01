package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.exoplayer.audio.TeeAudioProcessor;

import com.github.catvod.runtime.SileroRuntime;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

final class SpeechAudioWindows implements TeeAudioProcessor.AudioBufferSink {

    static final int SAMPLE_RATE = SileroRuntime.SAMPLE_RATE;
    static final int FRAME_SAMPLES = SileroRuntime.FRAME_SAMPLES;
    static final int SAMPLES_PER_MS = SAMPLE_RATE / 1000;
    static final float SPEECH_END_PROBABILITY = 0.35f;
    private static final int QUIET_FRAMES = 13;
    static final long QUIET_MS = (long) QUIET_FRAMES * FRAME_SAMPLES / SAMPLES_PER_MS;
    static final int MIN_TAIL_MS = 1_600;
    private static final int OPENING_MIN_MS = 1_600;
    private static final int WINDOW_MIN_MS = 6_000;

    private final File directory;
    private final long clipStartMs;
    private final int coreLimit;
    private final int firstWindow;
    private final int followingWindow;
    private final int overlap;
    private final int capacity;
    private final Scorer scorer;
    private final Consumer<Window> ready;
    private final Consumer<Exception> failed;
    private final float[] mono = new float[FRAME_SAMPLES];
    private final float[] probabilities;
    private byte[] pcm;
    private int channels;
    private int samples;
    private int clipFrom;
    private int start;
    private int end;
    private int examined;
    private int quiet;
    private boolean opening;
    private boolean speech;
    private boolean finished;

    SpeechAudioWindows(File directory, long clipStartMs, long startMs, long endMs, long clipEndMs, boolean opening,
                       long firstWindowMs, long followingWindowMs, long overlapMs, Scorer scorer,
                       Consumer<Window> ready, Consumer<Exception> failed) {
        this.directory = directory;
        this.clipStartMs = clipStartMs;
        this.opening = opening;
        this.scorer = scorer;
        this.ready = ready;
        this.failed = failed;
        firstWindow = samples(firstWindowMs);
        followingWindow = samples(followingWindowMs);
        overlap = samples(overlapMs);
        capacity = samples(clipEndMs - clipStartMs);
        coreLimit = samples(endMs - clipStartMs);
        probabilities = new float[frameCount(capacity)];
        advance(samples(startMs - clipStartMs), true);
    }

    @Override
    public void flush(int sampleRateHz, int channelCount, int encoding) {
        if (finished) return;
        if (sampleRateHz != SAMPLE_RATE || channelCount < 1 || channelCount > 2 || encoding != C.ENCODING_PCM_16BIT || channels != 0 && channels != channelCount) {
            fail(new IOException("Unsupported speech PCM format"));
        } else if (pcm == null) {
            channels = channelCount;
            pcm = new byte[Math.multiplyExact(capacity, channels * Short.BYTES)];
        }
    }

    @Override
    public void handleBuffer(ByteBuffer input) {
        if (finished || pcm == null) return;
        int stride = channels * Short.BYTES;
        try {
            while (input.remaining() >= stride && samples < capacity) {
                appendPcm(input, stride);
                if (samples % FRAME_SAMPLES == 0) scoreFrame(FRAME_SAMPLES);
                emitReadyWindows(false);
            }
        } catch (IOException | RuntimeException error) {
            fail(error);
        }
    }

    private void appendPcm(ByteBuffer input, int stride) {
        int count = Math.min(capacity - samples, Math.min(FRAME_SAMPLES - samples % FRAME_SAMPLES, input.remaining() / stride));
        input.get(pcm, samples * stride, count * stride);
        samples += count;
    }

    void finish() throws IOException {
        if (finished) return;
        if (coreLimit - samples > FRAME_SAMPLES || samples == 0) throw new IOException("Incomplete speech PCM");
        int remaining = samples % FRAME_SAMPLES;
        if (remaining != 0) scoreFrame(remaining);
        emitReadyWindows(true);
        finished = true;
    }

    private void scoreFrame(int frameSamples) throws IOException {
        mixFrame(frameSamples);
        probabilities[(samples - 1) / FRAME_SAMPLES] = scorer.score(mono);
    }

    private void mixFrame(int frameSamples) {
        int offset = (samples - frameSamples) * channels * Short.BYTES;
        for (int index = 0; index < frameSamples; index++) {
            int sum = 0;
            for (int channel = 0; channel < channels; channel++) {
                sum += (short) ((pcm[offset] & 255) | (pcm[offset + 1] << 8));
                offset += Short.BYTES;
            }
            mono[index] = sum / (32768f * channels);
        }
        Arrays.fill(mono, frameSamples, FRAME_SAMPLES, 0f);
    }

    private void emitReadyWindows(boolean complete) throws IOException {
        while (start < Math.min(samples, coreLimit)) {
            boolean endsInSilence = findQuietBoundary();
            if (isQuietWindow(complete)) {
                ready.accept(Window.silence(time(start), time(end)));
                advance(end, true);
                continue;
            }
            int clipEnd = endsInSilence ? end : Math.min(capacity, end + overlap);
            if (!complete && samples < clipEnd) return;
            emitWindow(Math.min(samples, clipEnd));
            opening = false;
            advance(end, !endsInSilence);
        }
    }

    private boolean isQuietWindow(boolean complete) {
        int availableEnd = complete ? Math.min(end, samples) : end;
        int lastFrame = frameCount(availableEnd);
        if (time(availableEnd) - time(start) < QUIET_MS || !complete && lastFrame > samples / FRAME_SAMPLES) return false;
        for (int frame = start / FRAME_SAMPLES; frame < lastFrame; frame++) if (!SpeechAudioAlignment.isConfirmedQuiet(probabilities[frame])) return false;
        return true;
    }

    private void emitWindow(int to) throws IOException {
        SpeechAudioAlignment alignment = SpeechAudioAlignment.from(clipStartMs, probabilities, clipFrom, to);
        ready.accept(new Window(writeAudio(clipFrom, to), time(start), time(end), time(clipFrom), time(to), alignment));
    }

    private File writeAudio(int from, int to) throws IOException {
        File audio = File.createTempFile("audio-subtitle-", ".wav", directory);
        int stride = channels * Short.BYTES;
        int size = (to - from) * stride;
        try {
            SpeechAudioFile.write(audio, ByteBuffer.wrap(pcm, from * stride, size).slice(), SAMPLE_RATE, channels);
        } catch (IOException | RuntimeException error) {
            audio.delete();
            throw error;
        }
        return audio;
    }

    private boolean findQuietBoundary() {
        int minimum = start + samples(opening ? OPENING_MIN_MS : WINDOW_MIN_MS);
        int last = Math.min(samples, end) / FRAME_SAMPLES;
        while (examined < last) {
            float probability = probabilities[examined++];
            speech |= probability >= 0.5f;
            quiet = speech && probability < SPEECH_END_PROBABILITY ? quiet + 1 : 0;
            int boundary = (examined - QUIET_FRAMES / 2) * FRAME_SAMPLES;
            if (quiet >= QUIET_FRAMES && boundary >= minimum && coreLimit - boundary >= samples(MIN_TAIL_MS)) {
                end = boundary;
                return true;
            }
        }
        return false;
    }

    private void advance(int next, boolean overlapStart) {
        start = next;
        clipFrom = overlapStart ? Math.max(0, start - overlap) : start;
        end = Math.min(coreLimit, start + (opening ? firstWindow : followingWindow));
        if (coreLimit - end < samples(MIN_TAIL_MS)) end = coreLimit;
        examined = start / FRAME_SAMPLES;
        speech = false;
        quiet = 0;
    }

    private void fail(Exception error) {
        finished = true;
        failed.accept(error);
    }

    private long time(int index) {
        return clipStartMs + index / SAMPLES_PER_MS;
    }

    private static int frameCount(int samples) {
        return (samples + FRAME_SAMPLES - 1) / FRAME_SAMPLES;
    }

    private static int samples(long durationMs) {
        return Math.toIntExact(durationMs * SAMPLES_PER_MS);
    }

    interface Scorer {

        float score(float[] samples) throws IOException;
    }

    record Window(@Nullable File audio, long startMs, long endMs, long clipStartMs, long clipEndMs, @Nullable SpeechAudioAlignment alignment) {

        private static Window silence(long startMs, long endMs) {
            return new Window(null, startMs, endMs, startMs, endMs, null);
        }

        boolean isSilent() {
            return audio == null;
        }

        void deleteAudio() {
            if (audio != null) audio.delete();
        }
    }
}
