package com.fongmi.android.tv.player.mpv;

import android.os.Handler;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Timeline;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.mpvplayer.audio.MpvAudioPcmCapture;

import com.fongmi.android.tv.player.audio.AudioPcmSource;
import com.fongmi.android.tv.player.audio.TranslationPcmBuffer;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class MpvSubtitleTap implements AudioPcmSource {

    private static final int MAX_FRAMES_PER_READ = 16;
    private static final int MAX_FRAMES_AT_END = 64;
    private static final ScheduledThreadPoolExecutor WORKER = createWorker();
    private final MpvPlayer player;
    private final MpvAudioPcmCapture reader;
    private final Handler handler;
    @Nullable private Capture active;
    @Nullable private ScheduledFuture<?> pump;

    MpvSubtitleTap(MpvPlayer player) {
        this.player = player;
        this.reader = player.getAudioPcmCapture();
        this.handler = new Handler(player.getApplicationLooper());
    }

    private static ScheduledThreadPoolExecutor createWorker() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> new Thread(task, "mpv PCM capture"));
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(10, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    boolean isAvailable() {
        return reader.isAvailable();
    }

    @Override
    public boolean capture(@Nullable Object token) {
        Capture previous = active;
        if (previous != null) previous.cancel();
        stopPump();
        active = null;
        if (token == null || previous != null) reader.stop();
        if (token == null) return true;
        if (!reader.start()) return false;
        Capture next = new Capture(token);
        next.position = getPosition();
        active = next;
        pump = WORKER.scheduleWithFixedDelay(() -> next.drain(MAX_FRAMES_PER_READ), 0, 20, TimeUnit.MILLISECONDS);
        return true;
    }

    @Override
    public void drain(Runnable onDrained) {
        Capture current = active;
        if (current == null) {
            onDrained.run();
            return;
        }
        stopPump();
        WORKER.execute(() -> {
            current.drain(MAX_FRAMES_AT_END);
            handler.post(onDrained);
        });
    }

    private void stopPump() {
        if (pump == null) return;
        pump.cancel(false);
        pump = null;
    }

    @Override
    public boolean restartCaptureOnTrackChange() {
        return true;
    }

    @Nullable
    @Override
    public Stream stream() {
        Capture current = active;
        if (current == null) return null;
        current.position = getPosition();
        return current.stream;
    }

    @Nullable
    private Position getPosition() {
        Timeline timeline = player.getCurrentTimeline();
        return timeline.isEmpty() ? null : new Position(timeline.getUidOfPeriod(player.getCurrentPeriodIndex()), player.getAudioPcmTimeOffsetUs());
    }

    private record Position(Object periodUid, long offsetUs) {
    }

    private record NativeStream(AudioFormat format, Object periodUid, TranslationPcmBuffer queue, long nativeGeneration, long offsetUs) implements Stream {

        @Override
        public Object generation() {
            return nativeGeneration;
        }

        boolean matches(Position position, MpvAudioPcmCapture.Frame frame) {
            return nativeGeneration == frame.generation && offsetUs == position.offsetUs()
                    && format.sampleRate == frame.sampleRate && Objects.equals(periodUid, position.periodUid());
        }
    }

    private final class Capture {

        private final Object token;
        @Nullable private volatile Position position;
        private boolean cancelled;
        @Nullable private volatile NativeStream stream;

        Capture(Object token) {
            this.token = token;
        }

        synchronized void cancel() {
            cancelled = true;
        }

        void drain(int maxFrames) {
            Position current = position;
            if (current == null) return;
            for (int index = 0; index < maxFrames; index++) {
                MpvAudioPcmCapture.Frame frame = readFrame();
                if (frame == null) return;
                offerFrame(current, frame);
            }
        }

        @Nullable
        private synchronized MpvAudioPcmCapture.Frame readFrame() {
            return cancelled ? null : reader.read();
        }

        private void offerFrame(Position position, MpvAudioPcmCapture.Frame frame) {
            NativeStream current = stream;
            boolean newStream = current == null || !current.matches(position, frame);
            if (newStream) {
                AudioFormat format = new AudioFormat(frame.sampleRate, 1, C.ENCODING_PCM_16BIT);
                current = new NativeStream(format, position.periodUid(), new TranslationPcmBuffer(token), frame.generation, position.offsetUs());
            }
            current.queue().offerTimed(ByteBuffer.wrap(frame.pcm), current.format(), frame.startUs + position.offsetUs(), frame.endUs + position.offsetUs());
            if (newStream) stream = current;
        }
    }
}
