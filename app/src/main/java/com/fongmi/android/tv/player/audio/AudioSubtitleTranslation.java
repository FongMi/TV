package com.fongmi.android.tv.player.audio;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.audio.AudioPcmSource;
import androidx.media3.common.audio.PlaybackPcmCapture;
import androidx.media3.common.audio.TimedPcmBuffer;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.TranslationFailureStreak;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

import okhttp3.WebSocket;

public final class AudioSubtitleTranslation implements Player.Listener {

    public static final int OUTPUT_PENDING = -1;

    private static final String TAG = "SubtitleTranslation";
    private static final int UPDATE_INTERVAL_MS = 40;
    private final Player player;
    private final AudioPcmSource tap;
    private final IntSupplier outputError;
    private final WebSocket.Factory factory;
    private final Handler handler;
    private final Runnable update = this::update;
    private final TranslationFailureStreak failures = new TranslationFailureStreak();
    @Nullable private AudioTranslationService.Selection selection;
    @Nullable private Consumer<String> subtitle;
    @Nullable private FailureListener failure;
    @Nullable private Object captureToken;
    @Nullable private TrackSelectionOverride selectedAudio;
    @Nullable private Object selectedAudioPeriod;
    @Nullable private MediaItem sourceItem;
    @Nullable private Object blockedGeneration;
    @Nullable private Object lastGeneration;
    @Nullable private RealtimeAudioTranslation session;
    @Nullable private AudioPcmSource.Stream sessionStream;
    private long subtitleOffsetMs;
    private long retryAtMs;
    private boolean drainingCapture;
    private boolean sessionSucceeded;
    private String displayed = "";

    public interface FailureListener {

        void onFailure(int message, boolean tryNext);
    }

    public AudioSubtitleTranslation(Player player, AudioPcmSource tap, WebSocket.Factory factory, IntSupplier outputError) {
        this.player = player;
        this.tap = tap;
        this.factory = factory;
        this.outputError = outputError;
        this.handler = new Handler(player.getApplicationLooper());
    }

    public void start(AudioTranslationService.Selection selection, Consumer<String> subtitle, FailureListener failure) {
        stop();
        this.selection = selection;
        this.subtitle = subtitle;
        this.failure = failure;
        this.selectedAudio = AudioTranslationService.selectedAudioTrack(player.getCurrentTracks());
        this.selectedAudioPeriod = getCurrentPeriodUid();
        this.sourceItem = player.getCurrentMediaItem();
        player.addListener(this);
        update();
    }

    public boolean isEnabled() {
        return selection != null;
    }

    public void setSubtitleOffsetMs(long offsetMs) {
        subtitleOffsetMs = offsetMs;
        if (session != null) session.setSubtitleOffsetMs(offsetMs);
    }

    public void stop() {
        if (!isEnabled()) return;
        player.removeListener(this);
        handler.removeCallbacks(update);
        stopCapture("stop");
        selection = null;
        subtitle = null;
        failure = null;
        blockedGeneration = null;
        lastGeneration = null;
        selectedAudio = null;
        selectedAudioPeriod = null;
        sourceItem = null;
        retryAtMs = 0;
        failures.reset();
    }

    private void stopCapture(String reason) {
        disableCapture();
        resetSession(reason);
    }

    private void disableCapture() {
        if (captureToken == null) return;
        captureToken = null;
        drainingCapture = false;
        tap.capture(null);
    }

    private void finishPlayback() {
        Object token = captureToken;
        if (token == null || drainingCapture) return;
        drainingCapture = true;
        long positionUs = player.getCurrentPosition() * 1_000;
        tap.drain(() -> finishPlayback(token, positionUs));
    }

    private void finishPlayback(Object token, long positionUs) {
        if (captureToken != token) return;
        drainingCapture = false;
        if (prepareSession()) session.finish(positionUs);
        disableCapture();
    }

    private void resetSession(String reason) {
        if (drainingCapture) disableCapture();
        if (session != null) {
            recordSessionSuccess(session);
            session.close(reason);
        }
        session = null;
        sessionStream = null;
        sessionSucceeded = false;
        show("");
    }

    private void show(String text) {
        if (text.equals(displayed)) return;
        displayed = text;
        if (subtitle != null) subtitle.accept(text);
    }

    public static int getOutputError(PlaybackPcmCapture.Status status) {
        return switch (status) {
            case AVAILABLE -> 0;
            case PENDING -> OUTPUT_PENDING;
            case PASSTHROUGH -> R.string.audio_translation_passthrough;
            case TUNNELING -> R.string.audio_translation_tunneling;
            case NATIVE_CAPTURE_UNAVAILABLE -> R.string.audio_translation_mpv_runtime;
            case UNSUPPORTED_OUTPUT -> R.string.audio_translation_pcm;
        };
    }

    public void onOutputChanged() {
        if (!isEnabled()) return;
        int error = outputError.getAsInt();
        if (error != 0 && error != OUTPUT_PENDING) failPlayback(error, "output");
    }

    public void resetForEpisode() {
        if (!isEnabled()) return;
        blockedGeneration = lastGeneration;
        stopCapture("episode");
    }

    @Override
    public void onPlaybackSuppressionReasonChanged(int reason) {
        if (reason != Player.PLAYBACK_SUPPRESSION_REASON_NONE && player.getPlaybackState() != Player.STATE_ENDED) stopCapture("playback_suppressed");
    }

    @Override
    public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
        if (!playWhenReady && reason != Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) stopCapture("pause");
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_ENDED) finishPlayback();
        else if (state == Player.STATE_IDLE) stopCapture("idle");
    }

    @Override
    public void onPositionDiscontinuity(@NonNull Player.PositionInfo oldPosition, @NonNull Player.PositionInfo newPosition, int reason) {
        boolean periodChanged = !Objects.equals(oldPosition.periodUid, newPosition.periodUid);
        if (periodChanged || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason == Player.DISCONTINUITY_REASON_SKIP || reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.positionMs != newPosition.positionMs) awaitNewStream("discontinuity");
        else if (reason == Player.DISCONTINUITY_REASON_SEEK) resetSession("seek");
    }

    @Override
    public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
        if (requiresSourceLanguage() && mediaItem != null && !isSameSource(mediaItem)) failPlayback(R.string.audio_translation_language_missing, "language");
        else resetSession("media_item");
    }

    @Override
    public void onTracksChanged(@NonNull Tracks tracks) {
        if (tracks.isEmpty()) return;
        TrackSelectionOverride next = AudioTranslationService.selectedAudioTrack(tracks);
        Object periodUid = getCurrentPeriodUid();
        if (selectedAudio != null && !selectedAudio.equals(next) && player.getPlaybackState() != Player.STATE_ENDED) {
            if (next != null && requiresSourceLanguage()) {
                failPlayback(R.string.audio_translation_language_missing, "language");
                return;
            }
            if (Objects.equals(selectedAudioPeriod, periodUid)) awaitNewStream("audio_track");
        }
        if (next != null) {
            selectedAudio = next;
            selectedAudioPeriod = periodUid;
        }
    }

    private boolean requiresSourceLanguage() {
        return selection != null && !selection.service().sourceLanguages().isEmpty();
    }

    private boolean isSameSource(MediaItem item) {
        if (sourceItem == null || !sourceItem.mediaId.equals(item.mediaId)) return false;
        return sourceItem.localConfiguration != null && item.localConfiguration != null && sourceItem.localConfiguration.uri.equals(item.localConfiguration.uri);
    }

    private void awaitNewStream(String reason) {
        blockedGeneration = lastGeneration;
        resetSession(reason);
    }

    private void update() {
        if (!isEnabled()) return;
        int state = player.getPlaybackState();
        if (session != null && session.isFinishing()) {
            updateFinishingSession();
        } else if (SystemClock.elapsedRealtime() >= retryAtMs && player.getPlayWhenReady() && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE && (state == Player.STATE_BUFFERING || state == Player.STATE_READY)) {
            if (captureToken == null) {
                captureToken = new Object();
                if (!tap.capture(captureToken)) {
                    failPlayback(R.string.audio_translation_pcm, "capture");
                    return;
                }
            }
            boolean playing = player.isPlaying();
            if (playing || state == Player.STATE_BUFFERING) updateSession(playing);
        }
        if (isEnabled()) handler.postDelayed(update, UPDATE_INTERVAL_MS);
    }

    private void updateFinishingSession() {
        if (reopenDiscontinuousSession()) return;
        if (handleSessionFailure()) return;
        boolean finished = session.isFinished();
        String text = session.getSubtitle();
        if (finished && text.isEmpty() && !session.hasPendingSubtitles()) resetSession("finish");
        else show(text);
    }

    private void updateSession(boolean playing) {
        if (playing || session == null) {
            int output = outputError.getAsInt();
            if (output != 0 && output != OUTPUT_PENDING) failPlayback(output, "output");
            if (output != 0 || !prepareSession()) return;
        }
        if (reopenDiscontinuousSession()) return;
        if (handleSessionFailure()) return;
        if (playing) {
            session.setPlaybackPositionUs(player.getCurrentPosition() * 1_000);
            show(session.getSubtitle());
        }
    }

    private boolean handleSessionFailure() {
        RealtimeAudioTranslation current = Objects.requireNonNull(session);
        int error = current.getError();
        recordSessionSuccess(current);
        if (error == 0) return false;
        if (current.hasPcmOverflow()) {
            failPlayback(error, "pcm_overflow");
        } else if (isConfigurationFailure(error) || !current.wasBlockedByRetryAfter() && failures.recordFailure()) {
            fail(error, true);
        } else {
            long delay = current.retryAfterMs();
            if (delay > 0) {
                retryAtMs = SystemClock.elapsedRealtime() + delay;
                disableCapture();
            }
            resetSession("retry_provider");
        }
        return true;
    }

    private static boolean isConfigurationFailure(int error) {
        return error == R.string.audio_translation_access || error == R.string.translation_custom_endpoint_unavailable || error == R.string.translation_custom_language_unsupported;
    }

    private void recordSessionSuccess(RealtimeAudioTranslation current) {
        if (sessionSucceeded || !current.hasReceivedTranslation()) return;
        sessionSucceeded = true;
        failures.reset();
    }

    private boolean reopenDiscontinuousSession() {
        if (!session.hasInputDiscontinuity()) return false;
        AudioPcmSource.Stream stream = sessionStream;
        boolean finishing = session.isFinishing();
        resetSession("pcm_discontinuity");
        if (stream != null && isCurrentStream(stream) && openSession(stream, stream.queue())) {
            long positionUs = player.getCurrentPosition() * 1_000;
            if (finishing) session.finish(positionUs);
            else if (player.isPlaying()) session.setPlaybackPositionUs(positionUs);
        }
        return true;
    }

    private boolean prepareSession() {
        AudioPcmSource.Stream stream = tap.stream();
        if (stream == null || isBlockedStream(stream) || !isCurrentStream(stream)) {
            if (sessionStream != null && isCurrentStream(sessionStream)) return true;
            resetSession("stream_unavailable");
            return false;
        }
        lastGeneration = stream.generation();
        blockedGeneration = null;
        TimedPcmBuffer queue = stream.queue();
        if (session != null && sessionStream != stream) resetSession("pcm_stream");
        if (queue.token != captureToken) return false;
        return session != null || openSession(stream, queue);
    }

    private boolean openSession(AudioPcmSource.Stream stream, TimedPcmBuffer queue) {
        AudioTranslationService.Selection current = Objects.requireNonNull(selection);
        if (requiresSourceLanguage() && !current.service().sourceLanguages().contains(current.sourceLanguage())) {
            failPlayback(R.string.audio_translation_language_missing, "language");
            return false;
        }
        if (current.service().isCustom()) {
            String language = current.service().trackLanguage(AudioTranslationService.selectedAudioLanguage(player.getCurrentTracks()));
            current = current.withSourceLanguage(language);
        }
        session = new RealtimeAudioTranslation(factory, current, queue, stream.format());
        session.setSubtitleOffsetMs(subtitleOffsetMs);
        sessionStream = stream;
        return true;
    }

    private boolean isBlockedStream(AudioPcmSource.Stream stream) {
        return blockedGeneration != null && blockedGeneration.equals(stream.generation());
    }

    private boolean isCurrentStream(AudioPcmSource.Stream stream) {
        Object periodUid = getCurrentPeriodUid();
        return periodUid != null && periodUid.equals(stream.periodUid());
    }

    @Nullable
    private Object getCurrentPeriodUid() {
        Timeline timeline = player.getCurrentTimeline();
        return timeline.isEmpty() ? null : timeline.getUidOfPeriod(player.getCurrentPeriodIndex());
    }

    private void failPlayback(int message, String stage) {
        AudioTranslationService.Selection current = selection;
        if (current != null) Log.w(TAG, "mode=audio provider=" + current.service().name() + " stage=" + stage + " failure=playback resource=" + message);
        fail(message, false);
    }

    private void fail(int message, boolean tryNext) {
        FailureListener callback = failure;
        stop();
        if (callback != null) callback.onFailure(message, tryNext);
    }
}
