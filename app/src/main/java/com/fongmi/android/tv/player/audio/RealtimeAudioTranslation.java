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
import androidx.media3.common.util.Util;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.TranslationRetryAfter;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Trans;

import java.io.IOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public final class RealtimeAudioTranslation {

    private static final String TAG = "SubtitleTranslation";
    private static final AtomicInteger NEXT_SESSION = new AtomicInteger();
    private static final int ACTIVE = 0;
    private static final int FINISHED = -1;
    private static final int CLOSED = -2;
    private static final int FINISH_TIMED_OUT = -3;
    private static final int INPUT_DISCONTINUITY = -4;
    private static final int MAX_SEND_QUEUE_BYTES = 64 * 1024;
    private static final int MAX_CAPTION_SEGMENT_LENGTH = 256;
    private static final long CONNECT_TIMEOUT_MS = 8_000;
    private static final long DRAIN_TIMEOUT_MS = 5_000;
    private static final long FINISH_RESPONSE_TIMEOUT_MS = 5_000;
    private static final long CAPTION_SEGMENT_GAP_MS = 3_500;
    private static final long MAX_AUDIO_DELAY_US = 1_500_000;
    private static final long PCM_CLOCK_TOLERANCE_US = 2_000;
    private static final ScheduledThreadPoolExecutor WORKER = createWorker();
    private static final OkHttpClient CLIENT = OkHttp.noRedirectBuilder().dispatcher(new Dispatcher()).pingInterval(15, TimeUnit.SECONDS).build();

    private final WebSocket.Factory factory;
    private final TimedPcmBuffer queue;
    private final AudioTranslationProtocol protocol;
    private final AudioTranslationService service;
    private final boolean convertToTraditional;
    private final AudioFormat format;
    private final int sessionId = NEXT_SESSION.incrementAndGet();
    private final Pcm16MonoConverter encoder;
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
    private long connectionStartedAtMs;
    private volatile long playbackPositionUs = C.TIME_UNSET;
    private volatile long finishingAtMs = -1;
    private volatile long finishSentAtMs = -1;
    private volatile boolean receivingCaption;
    private volatile boolean ready;
    private volatile boolean blockedByRetryAfter;
    private volatile boolean pcmOverflow;
    private volatile long firstTranslationAtNanos = C.TIME_UNSET;
    private final AudioCaptionBuffer captions;
    @Nullable private volatile AudioClock audioClock;
    @Nullable private WebSocket socket;
    @Nullable private volatile Connection connection;
    private String captionSource = "";
    private long lastCaptionAtMs;
    private int lastCaptionStreamTimeMs = -1;
    private boolean lastCaptionWasFinal;
    private String timedCaptionId = "";

    private record AudioClock(long startUs, long endUs) {
    }

    public static WebSocket openSocket(Request request, WebSocketListener listener) {
        return CLIENT.newWebSocket(request, listener);
    }

    public RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection, TimedPcmBuffer queue, AudioFormat format) {
        this(factory, selection, queue, format, false);
    }

    RealtimeAudioTranslation(WebSocket.Factory factory, AudioTranslationService.Selection selection, TimedPcmBuffer queue, AudioFormat format, boolean collectTranscript) {
        this.factory = factory;
        this.transcript = collectTranscript ? new Transcript() : null;
        this.service = selection.service();
        this.convertToTraditional = "zh-TW".equals(selection.targetLanguage()) && (service == AudioTranslationService.OPENAI || service == AudioTranslationService.DOUBAO);
        this.protocol = selection.protocol();
        this.captions = new AudioCaptionBuffer();
        this.queue = queue;
        this.format = format;
        this.encoder = new Pcm16MonoConverter(format, protocol.sampleRate());
        int frameBytes = protocol.sampleRate() * 2 * protocol.frameDurationMs() / 1000;
        this.audioFrame = frameBytes == 0 ? null : new byte[frameBytes];
        this.openedAtMs = SystemClock.elapsedRealtime();
        this.connectionStartedAtMs = openedAtMs;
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
        return transcript == null ? "" : convertCaption(transcript.text());
    }

    private String convertCaption(String text) {
        return convertToTraditional ? Trans.s2t(false, text) : text;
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

    boolean hasReceivedTranslation() {
        return firstTranslationAtNanos != C.TIME_UNSET;
    }

    boolean wasBlockedByRetryAfter() {
        return blockedByRetryAfter;
    }

    long retryAfterMs() {
        return service.isCustom() ? TranslationRetryAfter.remainingMillis(protocol.request().url()) : 0;
    }

    boolean hasPcmOverflow() {
        return pcmOverflow;
    }

    boolean hasInputDiscontinuity() {
        return sessionState.get() == INPUT_DISCONTINUITY;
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
        if (connection != null) connection.cancelReconnect();
    }

    private void cancelScheduledPump() {
        if (scheduledPump != null) scheduledPump.cancel(false);
        scheduledPump = null;
        nextPumpAtMs = Long.MAX_VALUE;
    }

    private void cancelConnection() {
        stopPump();
        connection = null;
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
            pumpSession();
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "pump_" + e.getClass().getSimpleName(), 0);
        }
        if (isActive()) schedulePump();
    }

    private void pumpSession() throws IOException {
        long now = SystemClock.elapsedRealtime();
        long end = finishingAtMs;
        long sentAt = finishSentAtMs;
        if (sentAt >= 0) {
            if (now - sentAt >= FINISH_RESPONSE_TIMEOUT_MS) onFinishTimeout();
        } else if (end >= 0 && now - end >= DRAIN_TIMEOUT_MS) {
            completeFinish(false, "pcm_drain");
        } else if (queue.hasOverflowed()) {
            pcmOverflow = true;
            fail(AudioTranslationProtocol.Type.FAILED, "pcm_overflow", 0);
        } else if (!ready && now - connectionStartedAtMs >= CONNECT_TIMEOUT_MS) {
            fail(AudioTranslationProtocol.Type.FAILED, "connect_timeout", 0);
        } else {
            pumpInput(end >= 0);
        }
    }

    private void onFinishTimeout() {
        if (protocol.acknowledgesFinish()) completeFinish(false, "finish_response");
        else onFinished();
    }

    private void pumpInput(boolean finishing) throws IOException {
        if (socket == null) openConnection("");
        Connection current = connection;
        if (!ready || current == null) return;
        if (finishing) current.cancelReconnect();
        sendAudio(finishing);
        if (finishing && queue.peek() == null) sendFinish();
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
        return ready ? deadlineMs : Math.min(deadlineMs, connectionStartedAtMs + CONNECT_TIMEOUT_MS);
    }

    private void onScheduledPump() {
        scheduledPump = null;
        nextPumpAtMs = Long.MAX_VALUE;
        pumpAudio();
    }

    private void openConnection(String handle) {
        Request request = protocol.request();
        if (service.isCustom() && TranslationRetryAfter.isWaiting(request.url())) {
            blockedByRetryAfter = true;
            fail(AudioTranslationProtocol.Type.LIMIT, "retry_after", 429);
            return;
        }
        Log.i(TAG, logPrefix() + " stage=connect");
        Connection attempt = new Connection(handle);
        connection = attempt;
        socket = factory.newWebSocket(request, attempt);
    }

    private void sendAudio(boolean finishing) throws IOException {
        long positionUs = playbackPositionUs;
        if (positionUs == C.TIME_UNSET) return;
        TimedPcmBuffer.Chunk chunk;
        while (isActive() && flushAudioFrame() && (chunk = queue.peek()) != null) {
            if (!finishing && chunk.endUs() < positionUs - MAX_AUDIO_DELAY_US) {
                if (service.isCustom() && audioClock != null) {
                    onInputDiscontinuity();
                    return;
                }
                queue.remove();
                continue;
            }
            if (!finishing && chunk.endUs() > positionUs + inputLeadUs()) return;
            if (!encodeChunk(chunk)) return;
        }
    }

    private boolean encodeChunk(TimedPcmBuffer.Chunk chunk) throws IOException {
        if (service.isCustom() && !isContinuous(audioClock, chunk)) {
            onInputDiscontinuity();
            return false;
        }
        queue.remove();
        updateAudioClock(chunk);
        if (service.isCustom() && audioClock.startUs() == C.TIME_UNSET) throw new IOException("Invalid realtime translation audio duration");
        queueEncodedAudio(encoder.encode(chunk.pcm()));
        return true;
    }

    private void onInputDiscontinuity() {
        if (!sessionState.compareAndSet(ACTIVE, INPUT_DISCONTINUITY)) return;
        Log.i(TAG, logPrefix() + " stage=pcm_discontinuity");
        cancelConnection();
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
        long sampleDuration = Util.sampleCountToDurationUs(frames, format.sampleRate);
        long startUs = clock == null ? chunk.startUs() : clock.startUs();
        if (!isContinuous(clock, chunk) || Math.abs(mediaDuration - sampleDuration) > PCM_CLOCK_TOLERANCE_US) startUs = C.TIME_UNSET;
        audioClock = new AudioClock(startUs, chunk.endUs());
    }

    private static boolean isContinuous(@Nullable AudioClock clock, TimedPcmBuffer.Chunk chunk) {
        return clock == null || Math.abs(chunk.startUs() - clock.endUs()) <= PCM_CLOCK_TOLERANCE_US;
    }

    private long captionPositionUs(int sourceEndTimeMs) {
        AudioClock clock = audioClock;
        if (sourceEndTimeMs < 0 || clock == null || clock.startUs() == C.TIME_UNSET) return C.TIME_UNSET;
        return Math.min(clock.startUs() + sourceEndTimeMs * 1_000L, clock.endUs());
    }

    private void sendFinish() throws IOException {
        if (!isActive() || connection == null || socket == null || !flushAudioFrame()) return;
        if (!encoderFinished) {
            encoderFinished = true;
            queueEncodedAudio(encoder.finish());
        }
        if (!isActive() || !flushAudioFrame()) return;
        if (audioFrame != null && audioFrameBytes > 0) {
            if (!sendFinalAudioFrame()) return;
            audioFrameBytes = 0;
        }
        if (!isActive()) return;
        finishSentAtMs = SystemClock.elapsedRealtime();
        Log.i(TAG, logPrefix() + " stage=finish_sent");
        if (!protocol.finishAudio(socket)) fail(AudioTranslationProtocol.Type.FAILED, "finish_send", 0);
    }

    private boolean sendFinalAudioFrame() throws IOException {
        if (service.isCustom()) return sendEncodedAudio(Arrays.copyOf(audioFrame, audioFrameBytes));
        Arrays.fill(audioFrame, audioFrameBytes, audioFrame.length, (byte) 0);
        return sendEncodedAudio(audioFrame);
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
        Connection current = connection;
        if (current == null || socket == null || !isActive()) return false;
        if (socket.queueSize() < MAX_SEND_QUEUE_BYTES && protocol.sendAudio(socket, pcm)) {
            current.onAudioSent();
            return true;
        }
        fail(AudioTranslationProtocol.Type.FAILED, "audio_send", 0);
        return false;
    }

    private void onReady() {
        if (ready) return;
        ready = true;
        Log.i(TAG, logPrefix() + " stage=ready");
        requestPump();
    }

    private void startConnection(WebSocket webSocket, String handle) {
        try {
            boolean started = handle.isEmpty() ? protocol.start(webSocket) : protocol.resume(webSocket, handle);
            if (!started) fail(AudioTranslationProtocol.Type.FAILED, "socket_setup", 0);
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "socket_setup_" + e.getClass().getSimpleName(), 0);
        }
    }

    private void readEvent(Connection source, WebSocket webSocket, Object message) {
        try {
            AudioTranslationProtocol.Event event = message instanceof String text ? protocol.read(text) : protocol.read((ByteString) message);
            if (event != null) dispatchEvent(source, webSocket, event);
        } catch (IOException | RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "message_" + e.getClass().getSimpleName(), 0);
        }
    }

    private void dispatchEvent(Connection source, WebSocket webSocket, AudioTranslationProtocol.Event event) throws IOException {
        switch (event.type()) {
            case READY -> onReady();
            case NEW_SEGMENT -> onNewSegment();
            case APPEND, FINAL -> appendSubtitle(event);
            case CAPTION -> onTimedCaption(Objects.requireNonNull(event.caption()));
            case FINISHED -> onFinished();
            case GO_AWAY -> WORKER.execute(() -> source.onGoAway(webSocket, event.timeLeftMs()));
            case RESUMPTION -> source.onResumption(webSocket, event.text());
            case FAILED, ACCESS, LIMIT -> fail(event.type(), "provider", event.code());
            case UPDATE -> throw new IOException("Unexpected translation update event");
        }
    }

    private void reconnect(Connection source, WebSocket previous, String handle) {
        if (socket != previous || isFinishing() || !source.detach()) return;
        source.cancelReconnect();
        onNewSegment();
        ready = false;
        socket = null;
        connectionStartedAtMs = SystemClock.elapsedRealtime();
        try {
            previous.close(1000, null);
            if (!isActive()) return;
            openConnection(handle);
        } catch (RuntimeException e) {
            fail(AudioTranslationProtocol.Type.FAILED, "reconnect_" + e.getClass().getSimpleName(), 0);
            return;
        }
        pumpAudio();
    }

    private void onTimedCaption(AudioTranslationProtocol.TimedCaption caption) {
        if (playbackPositionUs == C.TIME_UNSET) return;
        receivingCaption = true;
        try {
            if (isActive()) publishTimedCaption(caption);
        } finally {
            receivingCaption = false;
        }
    }

    private void publishTimedCaption(AudioTranslationProtocol.TimedCaption caption) {
        if (!timedCaptionId.equals(caption.id())) {
            captions.finishSegment();
            timedCaptionId = caption.id();
        }
        long positionUs = captionPositionUs(caption.endMs());
        long now = SystemClock.elapsedRealtime();
        var type = caption.complete() ? AudioTranslationProtocol.Type.FINAL : AudioTranslationProtocol.Type.UPDATE;
        captions.update(caption.text(), positionUs, now, type);
        if (caption.complete() && transcript != null) transcript.accept(new AudioTranslationProtocol.Event(type, caption.text()));
        recordFirstCaption(positionUs, 0);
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
        String text = convertCaption(captionSource.stripTrailing());
        int state = sessionState.get();
        if (state == ACTIVE || isFinishOutcome(state)) {
            long positionUs = captionPositionUs(event.sourceEndTimeMs());
            lastCaptionAtMs = SystemClock.elapsedRealtime();
            lastCaptionStreamTimeMs = event.streamTimeMs();
            recordFirstCaption(positionUs, lastCaptionAtMs - now);
            captions.update(text, positionUs, lastCaptionAtMs, event.type());
        }
    }

    private void recordFirstCaption(long positionUs, long formatMs) {
        if (firstTranslationAtNanos != C.TIME_UNSET) return;
        firstTranslationAtNanos = System.nanoTime();
        logFirstCaption(positionUs, formatMs);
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

    private void onConnectionFailed(Throwable failure, @Nullable Response response) {
        int status = response == null ? 0 : response.code();
        if (service.isCustom() && status == 429 && response != null) TranslationRetryAfter.record(protocol.request().url(), response.headers());
        fail(TranslationMessages.error(status), response == null ? "socket_" + failure.getClass().getSimpleName() : "socket_http", status);
    }

    private final class Connection extends WebSocketListener {

        private final String handle;
        private String checkpoint = "";
        private volatile long audioRevision;
        @Nullable private ScheduledFuture<?> reconnectTimeout;

        private Connection(String handle) {
            this.handle = handle;
        }

        private boolean isWaitingToResume() {
            return reconnectTimeout != null;
        }

        private void onAudioSent() {
            audioRevision++;
            checkpoint = "";
        }

        private void onGoAway(WebSocket webSocket, long timeLeftMs) {
            if (!isCurrent() || !ready || isFinishing() || isWaitingToResume()) return;
            if (!checkpoint.isEmpty()) {
                reconnect(this, webSocket, checkpoint);
                return;
            }
            reconnectTimeout = WORKER.schedule(this::onReconnectTimeout, timeLeftMs, TimeUnit.MILLISECONDS);
        }

        private void onResumption(WebSocket webSocket, String handle) {
            long revision = audioRevision;
            WORKER.execute(() -> updateCheckpoint(webSocket, handle, revision));
        }

        private void updateCheckpoint(WebSocket webSocket, String handle, long revision) {
            if (!isCurrent() || revision != audioRevision) return;
            checkpoint = handle;
            if (isWaitingToResume() && !checkpoint.isEmpty()) reconnect(this, webSocket, checkpoint);
        }

        private void onReconnectTimeout() {
            reconnectTimeout = null;
            if (isCurrent() && !isFinishing()) fail(AudioTranslationProtocol.Type.FAILED, "resume_timeout", 0);
        }

        private void cancelReconnect() {
            if (reconnectTimeout != null) reconnectTimeout.cancel(false);
            reconnectTimeout = null;
        }

        private synchronized boolean detach() {
            if (!isCurrent()) return false;
            connection = null;
            return true;
        }

        private synchronized void receive(WebSocket webSocket, Object message) {
            if (isCurrent()) readEvent(this, webSocket, message);
        }

        private boolean isCurrent() {
            return connection == this && isActive();
        }

        @Override
        public void onOpen(@NonNull WebSocket webSocket, @NonNull Response response) {
            if (isCurrent()) startConnection(webSocket, handle);
        }

        @Override
        public void onMessage(@NonNull WebSocket webSocket, @NonNull String message) {
            receive(webSocket, message);
        }

        @Override
        public void onMessage(@NonNull WebSocket webSocket, @NonNull ByteString message) {
            receive(webSocket, message);
        }

        @Override
        public synchronized void onClosing(@NonNull WebSocket webSocket, int code, @NonNull String reason) {
            if (isCurrent()) fail(AudioTranslationProtocol.Type.FAILED, "socket_close", code);
        }

        @Override
        public synchronized void onFailure(@NonNull WebSocket webSocket, @NonNull Throwable failure, @Nullable Response response) {
            if (isCurrent()) onConnectionFailed(failure, response);
        }
    }

    private int errorResource(AudioTranslationProtocol.Type error, int code) {
        if (service.isCustom() && code == 404) return R.string.translation_custom_endpoint_unavailable;
        if (service.isCustom() && code == 422) return R.string.translation_custom_language_unsupported;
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
        if (!sessionState.compareAndSet(ACTIVE, errorResource(errorType, code))) return;
        Log.w(TAG, logPrefix() + " stage=" + stage + " failure=" + errorType.name() + (code == 0 ? "" : " code=" + code));
        WORKER.execute(this::cancelConnection);
    }
}
