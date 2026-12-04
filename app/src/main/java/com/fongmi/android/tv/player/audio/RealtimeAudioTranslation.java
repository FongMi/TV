package com.fongmi.android.tv.player.audio;

import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor.AudioFormat;
import androidx.media3.common.audio.Pcm16MonoConverter;
import androidx.media3.common.audio.TimedPcmBuffer;
import androidx.media3.common.util.TimestampConsumer;

import com.fongmi.android.tv.R;

import java.io.IOException;
import java.util.Arrays;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public final class RealtimeAudioTranslation extends WebSocketListener {

    private static final String TAG = "SubtitleTranslation";
    private static final AtomicInteger NEXT_SESSION = new AtomicInteger();
    private static final int ACTIVE = 0;
    private static final int FINISHED = -1;
    private static final int CLOSED = -2;
    private static final int FINISH_TIMED_OUT = -3;
    private static final int MAX_SEND_QUEUE_BYTES = 64 * 1024;
    private static final int MAX_CAPTION_SEGMENT_LENGTH = 256;
    private static final long CONNECT_TIMEOUT_MS = 8_000;
    private static final long DRAIN_TIMEOUT_MS = 5_000;
    private static final long FINISH_RESPONSE_TIMEOUT_MS = 5_000;
    private static final long CAPTION_SEGMENT_GAP_MS = 3_500;
    private static final long MAX_AUDIO_DELAY_US = 1_500_000;
    private static final long PCM_CLOCK_TOLERANCE_US = 2_000;
    private static final ScheduledThreadPoolExecutor WORKER = createWorker();
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).pingInterval(15, TimeUnit.SECONDS).build();
    private static final CompletableFuture<TraditionalAudioCaption> CONVERTER = CompletableFuture.supplyAsync(TraditionalAudioCaption::new);

    private final WebSocket.Factory factory;
    private final TimedPcmBuffer queue;
    private final AudioTranslationProtocol protocol;
    private final AudioTranslationService service;
    private final AudioFormat format;
    private final int sessionId = NEXT_SESSION.incrementAndGet();
    private final Pcm16MonoConverter encoder;
    private final UnaryOperator<String> convertCaption;
    @Nullable private final Transcript transcript;
    @Nullable private final byte[] audioFrame;
    @Nullable private byte[] encodedFragment;
    private int audioFrameBytes;
    private int fragmentOffset;
    private boolean encoderFinished;
    private final AtomicInteger sessionState = new AtomicInteger(ACTIVE);
    private final AtomicBoolean pumpRequested = new AtomicBoolean();
    private final TimestampConsumer audioInputListener = this::onAudioInput;
    @Nullable private ScheduledFuture<?> scheduledPump;
    private long nextPumpAtMs = Long.MAX_VALUE;
    private final long openedAtMs;
    private volatile long playbackPositionUs = C.TIME_UNSET;
    private volatile long finishingAtMs = -1;
    private volatile long finishSentAtMs = -1;
    private volatile boolean receivingCaption;
    private volatile boolean ready;
    private volatile long firstTranslationAtNanos = C.TIME_UNSET;
    private final AudioCaptionBuffer captions;
    @Nullable private volatile AudioClock audioClock;
    @Nullable private WebSocket socket;
    private boolean connecting;
    private String captionSource = "";
    private long lastCaptionAtMs;
    private int lastCaptionStreamTimeMs = -1;
    private boolean lastCaptionWasFinal;

    private record AudioClock(long startUs, long endUs) {
    }

    public static WebSocket openSocket(Request request, WebSocketListener listener) {
        return CLIENT.newWebSocket(request, listener);
    }

    public RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection, TimedPcmBuffer queue, AudioFormat format) {
        this(factory, selection, queue, format, false);
    }

    RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection, TimedPcmBuffer queue, AudioFormat format, boolean collectTranscript) {
        this(factory, selection, queue, format, captionConverter(selection.targetLanguage()), collectTranscript);
    }

    private static UnaryOperator<String> captionConverter(String language) {
        return switch (language) {
            case "zh-TW" -> text -> CONVERTER.join().convert(text);
            case "zh-CN" -> text -> CONVERTER.join().toSimplified(text);
            default -> UnaryOperator.identity();
        };
    }

    RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection,
                             TimedPcmBuffer queue, AudioFormat format, UnaryOperator<String> convertCaption) {
        this(factory, selection, queue, format, convertCaption, false);
    }

    private RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection,
                                     TimedPcmBuffer queue, AudioFormat format, UnaryOperator<String> convertCaption, boolean collectTranscript) {
        this.factory = factory;
        this.convertCaption = convertCaption;
        this.transcript = collectTranscript ? new Transcript() : null;
        this.service = selection.service();
        this.protocol = selection.protocol();
        this.captions = new AudioCaptionBuffer();
        this.queue = queue;
        this.format = format;
        this.encoder = new Pcm16MonoConverter(format, protocol.sampleRate());
        int frameBytes = protocol.sampleRate() * 2 * protocol.frameDurationMs() / 1000;
        this.audioFrame = frameBytes == 0 ? null : new byte[frameBytes];
        this.openedAtMs = SystemClock.elapsedRealtime();
        queue.setInputListener(audioInputListener);
        requestPump();
    }

    private static ScheduledThreadPoolExecutor createWorker() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, task -> new Thread(task, "Audio subtitle translation"));
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(10, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    public void setPlaybackPositionUs(long positionUs) {
        if (playbackPositionUs == positionUs) return;
        playbackPositionUs = positionUs;
        requestPump();
    }

    public String getSubtitle() {
        long nowMs = SystemClock.elapsedRealtime();
        long endedAtMs = finishingAtMs;
        long positionUs = playbackPositionUs;
        if (endedAtMs >= 0) positionUs += TimeUnit.MILLISECONDS.toMicros(nowMs - endedAtMs);
        return captions.getSubtitle(positionUs, nowMs, endedAtMs >= 0, isFinished());
    }

    boolean hasPendingSubtitles() {
        return captions.hasWaitingPages();
    }

    void setSubtitleOffsetMs(long offsetMs) {
        captions.setOffsetMs(offsetMs);
    }

    long getFirstTranslationAtNanos() {
        return firstTranslationAtNanos;
    }

    String getCompletedTranslation() {
        return transcript == null ? "" : convertCaption.apply(transcript.text());
    }

    boolean isReady() {
        return ready;
    }

    public void finish(long positionUs) {
        if (finishingAtMs >= 0) return;
        playbackPositionUs = positionUs;
        finishingAtMs = SystemClock.elapsedRealtime();
        requestPump();
    }

    public boolean isFinishing() {
        return finishingAtMs >= 0;
    }

    public boolean isFinished() {
        return isFinishOutcome(sessionState.get()) && !receivingCaption;
    }

    boolean hasCompleted() {
        return sessionState.get() == FINISHED;
    }

    private static boolean isFinishOutcome(int state) {
        return state == FINISHED || state == FINISH_TIMED_OUT;
    }

    public int getError() {
        return Math.max(0, sessionState.get());
    }

    public void close() {
        close("close");
    }

    void close(String reason) {
        int previous = sessionState.getAndSet(CLOSED);
        if (previous == CLOSED) return;
        if (previous == ACTIVE) Log.i(TAG, logPrefix() + " stage=cancelled reason=" + reason);
        WORKER.execute(this::cancelConnection);
    }

    private boolean isActive() {
        return sessionState.get() == ACTIVE;
    }

    private void stopPump() {
        queue.clearInputListener(audioInputListener);
        cancelScheduledPump();
    }

    private void cancelScheduledPump() {
        if (scheduledPump != null) scheduledPump.cancel(false);
        scheduledPump = null;
        nextPumpAtMs = Long.MAX_VALUE;
    }

    private void cancelConnection() {
        stopPump();
        if (socket != null) {
            socket.cancel();
            socket = null;
        }
    }

    private void onAudioInput(long firstEndUs) {
        long positionUs = playbackPositionUs;
        if (queue.hasOverflowed() || ready && positionUs != C.TIME_UNSET && (isFinishing() || firstEndUs <= positionUs + inputLeadUs())) requestPump();
    }

    private void requestPump() {
        if (!isActive() || !pumpRequested.compareAndSet(false, true)) return;
        WORKER.execute(this::runRequestedPump);
    }

    private void runRequestedPump() {
        pumpRequested.set(false);
        pumpAudio();
    }

    private void pumpAudio() {
        if (!isActive()) return;
        try {
            long now = SystemClock.elapsedRealtime();
            long end = finishingAtMs;
            long sentAt = finishSentAtMs;
            if (sentAt >= 0) {
                if (now - sentAt >= FINISH_RESPONSE_TIMEOUT_MS) completeFinish(false, "finish_response");
            } else if (end >= 0 && now - end >= DRAIN_TIMEOUT_MS) {
                completeFinish(false, "pcm_drain");
            } else if (queue.hasOverflowed()) {
                fail(AudioTranslationProtocol.Type.FAILED, "pcm_overflow", 0);
            } else if (!ready && now - openedAtMs >= CONNECT_TIMEOUT_MS) {
                fail(AudioTranslationProtocol.Type.FAILED, "connect_timeout", 0);
            } else {
                if (!connecting) openConnection();
                if (ready) {
                    sendAudio(end >= 0);
                    if (end >= 0 && queue.peek() == null) sendFinish();
                }
            }
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "pump_" + e.getClass().getSimpleName(), 0);
        }
        if (isActive()) schedulePump();
    }

    private void schedulePump() {
        long nowMs = SystemClock.elapsedRealtime();
        long nextMs = nextPumpTimeMs();
        if (nextPumpAtMs == nextMs) return;
        cancelScheduledPump();
        if (nextMs == Long.MAX_VALUE) return;
        nextPumpAtMs = nextMs;
        scheduledPump = WORKER.schedule(this::onScheduledPump, Math.max(0, nextMs - nowMs), TimeUnit.MILLISECONDS);
    }

    private long nextPumpTimeMs() {
        if (finishSentAtMs >= 0) return finishSentAtMs + FINISH_RESPONSE_TIMEOUT_MS;
        long deadlineMs = finishingAtMs < 0 ? Long.MAX_VALUE : finishingAtMs + DRAIN_TIMEOUT_MS;
        return ready ? deadlineMs : Math.min(deadlineMs, openedAtMs + CONNECT_TIMEOUT_MS);
    }

    private void onScheduledPump() {
        scheduledPump = null;
        nextPumpAtMs = Long.MAX_VALUE;
        pumpAudio();
    }

    private void openConnection() {
        connecting = true;
        Log.i(TAG, logPrefix() + " stage=connect");
        socket = factory.newWebSocket(protocol.request(), this);
    }

    private void sendAudio(boolean finishing) throws IOException {
        long positionUs = playbackPositionUs;
        if (positionUs == C.TIME_UNSET) return;
        TimedPcmBuffer.Chunk chunk;
        while (isActive() && flushAudioFrame() && (chunk = queue.peek()) != null) {
            if (!finishing && chunk.endUs() < positionUs - MAX_AUDIO_DELAY_US) {
                queue.remove();
            } else if (finishing || chunk.endUs() <= positionUs + inputLeadUs()) {
                queue.remove();
                updateAudioClock(chunk);
                queueEncodedAudio(encoder.encode(chunk.pcm()));
            } else {
                return;
            }
        }
    }

    private long inputLeadUs() {
        AudioClock clock = audioClock;
        if (!protocol.returnsSourceEndTime() || clock != null && clock.startUs() == C.TIME_UNSET) return 0;
        return protocol.frameDurationMs() * 1_000L;
    }

    private void updateAudioClock(TimedPcmBuffer.Chunk chunk) {
        if (!protocol.returnsSourceEndTime()) return;
        AudioClock clock = audioClock;
        long mediaDuration = chunk.endUs() - chunk.startUs();
        long frames = chunk.pcm().length / format.bytesPerFrame;
        long sampleDuration = frames * C.MICROS_PER_SECOND / format.sampleRate;
        boolean continuous = clock == null || Math.abs(chunk.startUs() - clock.endUs()) <= PCM_CLOCK_TOLERANCE_US;
        long startUs = clock == null ? chunk.startUs() : clock.startUs();
        if (!continuous || Math.abs(mediaDuration - sampleDuration) > PCM_CLOCK_TOLERANCE_US) startUs = C.TIME_UNSET;
        audioClock = new AudioClock(startUs, chunk.endUs());
    }

    private long captionPositionUs(int sourceEndTimeMs) {
        AudioClock clock = audioClock;
        if (sourceEndTimeMs < 0 || clock == null || clock.startUs() == C.TIME_UNSET) return C.TIME_UNSET;
        return Math.min(clock.startUs() + sourceEndTimeMs * 1_000L, clock.endUs());
    }

    private void sendFinish() throws IOException {
        if (!isActive() || socket == null || !flushAudioFrame()) return;
        if (!encoderFinished) {
            encoderFinished = true;
            queueEncodedAudio(encoder.finish());
        }
        if (!isActive() || !flushAudioFrame()) return;
        if (audioFrame != null && audioFrameBytes > 0) {
            Arrays.fill(audioFrame, audioFrameBytes, audioFrame.length, (byte) 0);
            if (!sendEncodedAudio(audioFrame)) return;
            audioFrameBytes = 0;
        }
        finishSentAtMs = SystemClock.elapsedRealtime();
        Log.i(TAG, logPrefix() + " stage=finish_sent");
        if (!protocol.finishAudio(socket)) fail(AudioTranslationProtocol.Type.FAILED, "finish_send", 0);
    }

    private void completeFinish(boolean success, String stage) {
        if (!sessionState.compareAndSet(ACTIVE, success ? FINISHED : FINISH_TIMED_OUT)) return;
        if (success) {
            Log.i(TAG, logPrefix() + " stage=" + stage);
            WORKER.execute(this::closeSocket);
        } else {
            Log.w(TAG, logPrefix() + " stage=" + stage + " failure=timeout");
            WORKER.execute(this::cancelConnection);
        }
    }

    private void closeSocket() {
        stopPump();
        if (socket != null) socket.close(1000, null);
    }

    private void queueEncodedAudio(byte[] encoded) throws IOException {
        if (encoded.length == 0) return;
        if (audioFrame == null) {
            sendEncodedAudio(encoded);
        } else {
            encodedFragment = encoded;
            fragmentOffset = 0;
        }
    }

    private boolean flushAudioFrame() throws IOException {
        if (audioFrame == null) return true;
        while (true) {
            fillAudioFrame();
            if (audioFrameBytes < audioFrame.length) return true;
            if (!sendEncodedAudio(audioFrame)) return false;
            audioFrameBytes = 0;
        }
    }

    private void fillAudioFrame() {
        if (audioFrame == null || encodedFragment == null) return;
        int bytes = Math.min(audioFrame.length - audioFrameBytes, encodedFragment.length - fragmentOffset);
        System.arraycopy(encodedFragment, fragmentOffset, audioFrame, audioFrameBytes, bytes);
        audioFrameBytes += bytes;
        fragmentOffset += bytes;
        if (fragmentOffset == encodedFragment.length) encodedFragment = null;
    }

    private boolean sendEncodedAudio(byte[] pcm) throws IOException {
        if (socket == null || !isActive()) return false;
        if (socket.queueSize() < MAX_SEND_QUEUE_BYTES && protocol.sendAudio(socket, pcm)) return true;
        fail(AudioTranslationProtocol.Type.FAILED, "audio_send", 0);
        return false;
    }

    private void onReady() {
        if (ready) return;
        ready = true;
        Log.i(TAG, logPrefix() + " stage=ready");
        requestPump();
    }

    @Override
    public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
        if (!isActive()) return;
        try {
            if (!protocol.start(webSocket)) fail(AudioTranslationProtocol.Type.FAILED, "socket_setup", 0);
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "socket_setup_" + e.getClass().getSimpleName(), 0);
        }
    }

    @Override
    public void onMessage(@NonNull WebSocket webSocket, @NonNull String message) {
        if (isActive()) readEvent(message);
    }

    @Override
    public void onMessage(@NonNull WebSocket webSocket, @NonNull ByteString message) {
        if (isActive()) readEvent(message);
    }

    private void readEvent(Object message) {
        try {
            AudioTranslationProtocol.Event event = message instanceof String text ? protocol.read(text) : protocol.read((ByteString) message);
            if (event == null) return;
            switch (event.type()) {
                case READY -> onReady();
                case NEW_SEGMENT -> onNewSegment();
                case APPEND, FINAL -> appendSubtitle(event);
                case FINISHED -> onFinished();
                case FAILED, ACCESS, LIMIT -> fail(event.type(), "provider", event.code());
            }
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "message_" + e.getClass().getSimpleName(), 0);
        }
    }

    private void appendSubtitle(AudioTranslationProtocol.Event event) {
        if (playbackPositionUs == C.TIME_UNSET) return;
        if (transcript != null) transcript.accept(event);
        if (event.text().isEmpty()) {
            if (event.type() == AudioTranslationProtocol.Type.FINAL) finishCaptionSegment();
            return;
        }
        receivingCaption = true;
        try {
            if (isActive()) publishSubtitle(event);
        } finally {
            receivingCaption = false;
        }
    }

    private void publishSubtitle(AudioTranslationProtocol.Event event) {
        long now = SystemClock.elapsedRealtime();
        boolean append = event.type() == AudioTranslationProtocol.Type.APPEND;
        String incoming = event.text();
        if (append ? endsCaptionSegment(now, event.streamTimeMs()) : startsNewCaption(incoming)) finishCaptionSegment();
        captionSource = (append ? captionSource + incoming : incoming).stripLeading();
        lastCaptionWasFinal = event.type() == AudioTranslationProtocol.Type.FINAL;
        if (captionSource.isBlank()) return;
        String text = convertCaption.apply(captionSource.stripTrailing());
        int state = sessionState.get();
        if (state == ACTIVE || isFinishOutcome(state)) {
            long positionUs = captionPositionUs(event.sourceEndTimeMs());
            lastCaptionAtMs = SystemClock.elapsedRealtime();
            lastCaptionStreamTimeMs = event.streamTimeMs();
            if (firstTranslationAtNanos == C.TIME_UNSET && !text.isBlank()) {
                firstTranslationAtNanos = System.nanoTime();
                logFirstCaption(positionUs, lastCaptionAtMs - now);
            }
            captions.update(text, positionUs, lastCaptionAtMs, event.type());
        }
    }

    private boolean startsNewCaption(String text) {
        return lastCaptionWasFinal && !text.startsWith(captionSource) && !captionSource.startsWith(text);
    }

    private boolean endsCaptionSegment(long now, int streamTimeMs) {
        long gapMs = lastCaptionStreamTimeMs >= 0 && streamTimeMs >= lastCaptionStreamTimeMs
                ? streamTimeMs - lastCaptionStreamTimeMs : now - lastCaptionAtMs;
        return captionSource.length() >= MAX_CAPTION_SEGMENT_LENGTH || gapMs >= CAPTION_SEGMENT_GAP_MS || endsSentence(captionSource);
    }

    private void finishCaptionSegment() {
        captions.finishSegment();
        captionSource = "";
        lastCaptionStreamTimeMs = -1;
        lastCaptionWasFinal = false;
    }

    private void onNewSegment() {
        if (transcript != null) transcript.finishSegment();
        finishCaptionSegment();
    }

    private void onFinished() {
        if (finishSentAtMs < 0) {
            fail(AudioTranslationProtocol.Type.FAILED, "unexpected_finish", 0);
            return;
        }
        if (transcript != null) transcript.finishSegment();
        completeFinish(true, "finished");
    }

    private static final class Transcript {

        private final StringJoiner segments = new StringJoiner(" ");
        private final StringBuilder pending = new StringBuilder();

        void accept(AudioTranslationProtocol.Event event) {
            String text = event.text();
            if (event.type() == AudioTranslationProtocol.Type.APPEND) {
                pending.append(text);
                return;
            }
            if (!text.isBlank()) {
                pending.setLength(0);
                pending.append(text);
            }
            finishSegment();
        }

        void finishSegment() {
            String text = pending.toString().strip();
            if (!text.isEmpty()) segments.add(text);
            pending.setLength(0);
        }

        String text() {
            return segments.toString();
        }
    }

    private void logFirstCaption(long positionUs, long formatMs) {
        String lag = positionUs == C.TIME_UNSET ? "" : " sourceLagMs=" + (playbackPositionUs - positionUs) / 1_000L;
        Log.i(TAG, logPrefix() + " stage=first_caption formatMs=" + formatMs + lag);
    }

    private static boolean endsSentence(String text) {
        text = text.stripTrailing();
        return !text.isEmpty() && "。！？!?".indexOf(text.charAt(text.length() - 1)) >= 0;
    }

    @Override
    public void onClosing(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
        fail(AudioTranslationProtocol.Type.FAILED, "socket_close", code);
    }

    @Override
    public void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable failure, @Nullable Response response) {
        int status = response == null ? 0 : response.code();
        fail(TranslationMessages.error(status), response == null ? "socket_" + failure.getClass().getSimpleName() : "socket_http", status);
    }

    private static int errorResource(AudioTranslationProtocol.Type error) {
        return switch (error) {
            case ACCESS -> R.string.audio_translation_access;
            case LIMIT -> R.string.audio_translation_limit;
            default -> R.string.audio_translation_failed;
        };
    }

    private String logPrefix() {
        return "mode=audio provider=" + service.name() + " session=" + sessionId + " elapsedMs=" + (SystemClock.elapsedRealtime() - openedAtMs);
    }

    private void fail(AudioTranslationProtocol.Type errorType, String stage, int code) {
        if (!sessionState.compareAndSet(ACTIVE, errorResource(errorType))) return;
        Log.w(TAG, logPrefix() + " stage=" + stage + " failure=" + errorType.name() + (code == 0 ? "" : " code=" + code));
        WORKER.execute(this::cancelConnection);
    }
}
