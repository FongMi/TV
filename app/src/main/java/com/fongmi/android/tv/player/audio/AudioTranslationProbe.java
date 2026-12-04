package com.fongmi.android.tv.player.audio;

import android.content.res.Resources;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.TimedPcmBuffer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.subtitle.TimedAudioTranslationProbe;
import com.fongmi.android.tv.setting.AudioTranslationSetting;
import com.google.common.io.ByteStreams;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;

import okhttp3.WebSocket;

public final class AudioTranslationProbe {

    public record Result(String translation, long elapsedNanos, int error) {
    }

    static final AudioFormat SAMPLE_FORMAT = new AudioFormat(16_000, 1, C.ENCODING_PCM_16BIT);
    private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(19);
    private static final long SAMPLE_INTERVAL_MS = 25;
    private static final int SAMPLE_CHUNK_BYTES = SAMPLE_FORMAT.sampleRate * SAMPLE_FORMAT.bytesPerFrame * 40 / 1_000;

    private final Resources resources;
    private final WebSocket.Factory socketFactory;
    private final TimedAudioTranslationProbe timed = new TimedAudioTranslationProbe();
    private volatile boolean cancelled;
    @Nullable private volatile RealtimeAudioTranslation session;

    public AudioTranslationProbe(Resources resources) {
        this(resources, RealtimeAudioTranslation::openSocket);
    }

    AudioTranslationProbe(Resources resources, WebSocket.Factory socketFactory) {
        this.resources = resources;
        this.socketFactory = socketFactory;
    }

    public Result run(AudioTranslationService.Selection selection) {
        return run(selection, true);
    }

    public long measureLatency(AudioTranslationService.Selection selection) {
        return run(selection, false).elapsedNanos();
    }

    private Result run(AudioTranslationService.Selection selection, boolean completeSample) {
        if (cancelled) return failed(R.string.audio_translation_test_no_result);
        try (InputStream input = resources.openRawResource(R.raw.audio_translation_probe)) {
            byte[] bytes = ByteStreams.toByteArray(input);
            if (cancelled) return failed(R.string.audio_translation_test_no_result);
            if (bytes.length == 0 || bytes.length % SAMPLE_FORMAT.bytesPerFrame != 0) return failed(R.string.audio_translation_test_failed);
            return probeSample(selection, bytes, completeSample);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(R.string.audio_translation_test_no_result);
        } catch (IOException | RuntimeException e) {
            return failed(R.string.audio_translation_test_failed);
        }
    }

    private Result probeSample(AudioTranslationService.Selection selection, byte[] sample, boolean completeSample) throws InterruptedException {
        AudioTranslationService service = selection.service();
        if (!service.supportsRealtime()) return runTimedProbe(selection, sample);
        if (service.isCustom()) {
            Result result = runTimedProbe(selection, sample);
            if (cancelled || result.error() != R.string.translation_custom_endpoint_unavailable) return result;
        }
        return runRealtimeProbe(selection, sample, completeSample);
    }

    private Result runTimedProbe(AudioTranslationService.Selection selection, byte[] sample) {
        var config = AudioTranslationSetting.prefetchConfig(selection);
        var result = timed.run(config, selection.sourceLanguage(), selection.targetLanguage(), sample, SAMPLE_FORMAT.sampleRate);
        return result.error() == 0 ? new Result(result.translation(), result.elapsedNanos(), 0) : failed(result.error());
    }

    private Result runRealtimeProbe(AudioTranslationService.Selection selection, byte[] sample, boolean completeSample) throws InterruptedException {
        TimedPcmBuffer buffer = new TimedPcmBuffer(this);
        long startNanos = System.nanoTime();
        RealtimeAudioTranslation current = new RealtimeAudioTranslation(socketFactory, selection, buffer, SAMPLE_FORMAT, completeSample);
        session = current;
        try {
            return awaitTranslation(current, buffer, sample, startNanos, completeSample);
        } finally {
            current.close("probe");
            session = null;
        }
    }

    private Result awaitTranslation(RealtimeAudioTranslation current, TimedPcmBuffer buffer, byte[] sample, long startNanos, boolean completeSample) throws InterruptedException {
        long durationUs = sample.length / SAMPLE_FORMAT.bytesPerFrame * C.MICROS_PER_SECOND / SAMPLE_FORMAT.sampleRate;
        long readyNanos = startNanos;
        int queued = 0;
        while (!cancelled && System.nanoTime() - startNanos < TIMEOUT_NANOS) {
            Result result = pollResult(current, startNanos, completeSample);
            if (result != null) return result;
            long nowNanos = System.nanoTime();
            if (!current.isReady()) {
                readyNanos = nowNanos;
            } else if (!current.isFinishing()) {
                long positionUs = Math.min(durationUs, TimeUnit.NANOSECONDS.toMicros(nowNanos - readyNanos));
                queued = queueSample(buffer, sample, positionUs, durationUs, queued);
                current.setPlaybackPositionUs(positionUs);
                if (queued == sample.length) current.finish(durationUs);
            }
            Thread.sleep(SAMPLE_INTERVAL_MS);
        }
        return failed(cancelled ? R.string.audio_translation_test_no_result : R.string.audio_translation_test_failed);
    }

    @Nullable
    private Result pollResult(RealtimeAudioTranslation current, long startNanos, boolean completeSample) {
        int error = current.getError();
        if (error != 0) return failed(testError(error));
        boolean finished = current.isFinished();
        long firstTranslationAtNanos = current.getFirstTranslationAtNanos();
        long elapsedNanos = firstTranslationAtNanos == C.TIME_UNSET ? 0 : firstTranslationAtNanos - startNanos;
        if (!completeSample && elapsedNanos > 0) return new Result("", elapsedNanos, 0);
        return finished ? completedResult(current, elapsedNanos) : null;
    }

    private Result completedResult(RealtimeAudioTranslation current, long elapsedNanos) {
        if (!current.hasCompleted()) return failed(R.string.audio_translation_test_failed);
        if (elapsedNanos == 0) return failed(R.string.audio_translation_test_no_result);
        String translation = current.getCompletedTranslation();
        return translation.isBlank() ? failed(R.string.audio_translation_test_no_result) : new Result(translation, elapsedNanos, 0);
    }

    private static int queueSample(TimedPcmBuffer buffer, byte[] sample, long positionUs, long durationUs, int queued) {
        int played = positionUs == durationUs ? sample.length : (int) (positionUs * SAMPLE_FORMAT.sampleRate / C.MICROS_PER_SECOND) * SAMPLE_FORMAT.bytesPerFrame;
        while (queued < played) {
            int length = Math.min(SAMPLE_CHUNK_BYTES, played - queued);
            buffer.offer(ByteBuffer.wrap(sample, queued, length), queued / SAMPLE_FORMAT.bytesPerFrame, SAMPLE_FORMAT, 0);
            queued += length;
        }
        return queued;
    }

    private static int testError(int error) {
        if (error == R.string.audio_translation_access) return error;
        if (error == R.string.translation_custom_endpoint_unavailable || error == R.string.translation_custom_language_unsupported) return error;
        if (error == R.string.audio_translation_limit) return R.string.content_translation_rate_limited;
        return R.string.audio_translation_test_failed;
    }

    private static Result failed(int error) {
        return new Result("", 0, error);
    }

    public void cancel() {
        cancelled = true;
        timed.cancel();
        RealtimeAudioTranslation current = session;
        if (current != null) current.close("probe_cancelled");
    }
}
