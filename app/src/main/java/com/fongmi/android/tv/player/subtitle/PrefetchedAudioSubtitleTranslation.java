package com.fongmi.android.tv.player.subtitle;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.HlsAdTimeline;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.hls.HlsManifest;
import androidx.media3.mpvplayer.MpvPlayer;
import androidx.media3.transformer.ExportException;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.exo.AudioSubtitleClip;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import okhttp3.Call;

public final class PrefetchedAudioSubtitleTranslation {

    private static final String TAG = "AudioSubtitlePrefetch";
    private static final long FIRST_WINDOW_MS = 6_000;
    private static final long WINDOW_MS = 12_000;
    private static final long CONTEXT_MS = 1_500;
    private static final long LOOKAHEAD_MS = 18_000;
    private static final long POLL_MS = 100;
    private static final int MAX_CACHED_WINDOWS = 256;

    @Nullable private final Call.Factory calls;
    @Nullable private Session session;
    private long subtitleOffsetMs;

    public PrefetchedAudioSubtitleTranslation() {
        this(null);
    }

    PrefetchedAudioSubtitleTranslation(@Nullable Call.Factory calls) {
        this.calls = calls;
    }

    public boolean isRunning() {
        return session != null;
    }

    public void setSubtitleOffsetMs(long offsetMs) {
        if (subtitleOffsetMs == offsetMs) return;
        subtitleOffsetMs = offsetMs;
        if (session != null) session.onSubtitleOffsetChanged();
    }

    public void start(Player player, MediaItem item, DataSource.Factory dataSource, int audioChannels, Config config, String language, BooleanSupplier current,
                      Consumer<String> output, Runnable stopped, IntConsumer failed) {
        Session next = new Session(player, item, dataSource, audioChannels, new AudioWindowTranslation(config, calls), language, current, output, stopped, failed);
        cancel();
        session = next;
        player.addListener(next);
        next.scheduleUpdate(0);
    }

    public void cancel() {
        if (session == null) return;
        Session previous = session;
        previous.close();
        previous.stopped.run();
    }

    private final class Session implements Player.Listener {

        private final Player player;
        private final MediaItem item;
        private final DataSource.Factory dataSource;
        private final int audioChannels;
        private final AudioWindowTranslation translator;
        private final String language;
        private final BooleanSupplier current;
        private final Consumer<String> output;
        private final Runnable stopped;
        private final IntConsumer failed;
        private final Handler handler;
        private final Runnable tick = this::update;
        private final TreeMap<Long, CachedWindow> cache = new TreeMap<>();
        @Nullable private HlsManifest snapshot;
        @Nullable private HlsAdTimeline adTimeline;
        @Nullable private Job job;
        @Nullable private Job prepared;
        private long nextMs;
        private boolean first = true;
        private boolean offsetChanged;
        private String displayed = "";

        private Session(Player player, MediaItem item, DataSource.Factory dataSource, int audioChannels, AudioWindowTranslation translator, String language,
                        BooleanSupplier current, Consumer<String> output, Runnable stopped, IntConsumer failed) {
            this.player = player;
            this.item = item;
            this.dataSource = dataSource;
            this.audioChannels = audioChannels;
            this.translator = translator;
            this.language = language;
            this.current = current;
            this.output = output;
            this.stopped = stopped;
            this.failed = failed;
            handler = new Handler(player.getApplicationLooper());
            if (item.adblock) {
                if (player instanceof MpvPlayer mpv) adTimeline = mpv.getHlsAdTimeline();
                else snapshot = AudioSubtitleClip.getHlsSnapshot(player.getCurrentTimeline(), player.getCurrentMediaItemIndex());
            }
            nextMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
        }

        @Override
        public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
            if (session != this || (reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) return;
            if (oldPosition.positionMs == newPosition.positionMs) return;
            long positionMs = Math.max(0, subtitlePositionMs(newPosition.positionMs));
            if (!contains(job, positionMs)) moveTo(positionMs);
            scheduleUpdate(0);
        }

        @Override
        public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            if (session == this && reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) restartAt(player.getCurrentPosition());
        }

        private void restartAt(long positionMs) {
            reset(Math.max(0, subtitlePositionMs(positionMs)));
            scheduleUpdate(0);
        }

        private void onSubtitleOffsetChanged() {
            offsetChanged = true;
            scheduleUpdate(0);
        }

        @Override
        public void onTimelineChanged(Timeline timeline, int reason) {
            if (session != this || !item.adblock || !usable()) return;
            if (player instanceof MpvPlayer mpv) {
                HlsAdTimeline updated = mpv.getHlsAdTimeline();
                if (Objects.equals(adTimeline, updated)) return;
                if (updated == null) {
                    close();
                    failed.accept(R.string.content_translation_failed);
                    return;
                }
                boolean sameAudio = adTimeline != null && adTimeline.matchesBefore(updated, Util.msToUs(audioHorizonMs()));
                adTimeline = updated;
                if (sameAudio) return;
            } else {
                HlsManifest updated = AudioSubtitleClip.getHlsSnapshot(timeline, player.getCurrentMediaItemIndex());
                if (snapshot == updated || snapshot != null && updated != null && snapshot.mediaPlaylist == updated.mediaPlaylist) return;
                snapshot = updated;
            }
            cache.clear();
            show("");
            restartAt(player.getCurrentPosition());
        }

        private long audioHorizonMs() {
            long endMs = Math.max(nextMs, subtitlePositionMs(player.getCurrentPosition()));
            if (job != null) endMs = Math.max(endMs, job.clipEndMs);
            if (prepared != null) endMs = Math.max(endMs, prepared.clipEndMs);
            if (!cache.isEmpty()) endMs = Math.max(endMs, cache.lastEntry().getValue().clipEndMs());
            return endMs;
        }

        @Override
        public void onEvents(Player player, Player.Events events) {
            if (session != this) return;
            if (!usable()) cancel();
            else if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) scheduleUpdate(0);
        }

        private boolean usable() {
            int state = player.getPlaybackState();
            return state != Player.STATE_IDLE && state != Player.STATE_ENDED && current.getAsBoolean();
        }

        private void update() {
            if (session != this) return;
            if (!usable()) {
                cancel();
                return;
            }
            long subtitlePositionMs = subtitlePositionMs(player.getCurrentPosition());
            long sourcePositionMs = Math.max(0, subtitlePositionMs);
            if (offsetChanged) alignWindows(sourcePositionMs);
            boolean playing = player.isPlaying();
            if (job == null && (first || playing)) {
                if (sourcePositionMs - nextMs >= WINDOW_MS) reset(sourcePositionMs);
                prepareWindows(sourcePositionMs, player.getDuration(), playing);
            }
            if (session != this) return;
            if (playing && job != null && job.task != null) {
                if (prepared == null) prepareFollowingWindow(sourcePositionMs, player.getDuration());
                if (job.uploaded && prepared != null && prepared.audio != null && prepared.task == null) {
                    transcribe(prepared, prepared.audio);
                }
            }
            show(activeText(subtitlePositionMs));
            if (session == this && playing) scheduleUpdate(POLL_MS);
        }

        private long subtitlePositionMs(long playbackPositionMs) {
            return playbackPositionMs - subtitleOffsetMs;
        }

        private void alignWindows(long positionMs) {
            offsetChanged = false;
            if (windowAt(positionMs) == null && !contains(job, positionMs)) moveTo(positionMs);
        }

        private boolean contains(@Nullable Job window, long positionMs) {
            return window != null && window.startMs <= positionMs && positionMs < window.endMs;
        }

        @Nullable
        private CachedWindow windowAt(long positionMs) {
            Map.Entry<Long, CachedWindow> hit = cache.floorEntry(positionMs);
            return hit == null || hit.getValue().endMs() <= positionMs ? null : hit.getValue();
        }

        private void prepareWindows(long positionMs, long durationMs, boolean playing) {
            while (nextMs < durationMs && nextMs <= positionMs + LOOKAHEAD_MS) {
                CachedWindow hit = windowAt(nextMs);
                if (hit == null) {
                    startCurrentWindow(durationMs);
                    return;
                }
                advanceTo(hit.endMs());
                if (!playing) return;
            }
        }

        private void startCurrentWindow(long durationMs) {
            if (contains(prepared, nextMs)) {
                Job window = prepared;
                prepared = null;
                job = window;
                if (window.failure != null) fail(window, window.failure);
                else if (window.transcript != null) translate(window, window.transcript);
                else if (window.audio != null && window.task == null) transcribe(window, window.audio);
                return;
            }
            discardPreparedWindow();
            job = createWindow(nextMs, durationMs, first);
            extract(job);
        }

        private void prepareFollowingWindow(long positionMs, long durationMs) {
            long startMs = Math.max(job.endMs, positionMs);
            if (startMs >= durationMs || startMs > positionMs + LOOKAHEAD_MS || windowAt(startMs) != null) return;
            prepared = createWindow(startMs, durationMs, false);
            extract(prepared);
        }

        private void scheduleUpdate(long delayMs) {
            handler.removeCallbacks(tick);
            handler.postDelayed(tick, delayMs);
        }

        private String activeText(long positionMs) {
            AudioWindowTranslation.Caption active = job == null ? null : activeCaption(job.translated, positionMs, null);
            var nearby = cache.subMap(positionMs - WINDOW_MS - CONTEXT_MS, true, positionMs + CONTEXT_MS, true);
            for (CachedWindow window : nearby.values()) active = activeCaption(window.captions(), positionMs, active);
            return active == null ? "" : active.text();
        }

        private Job createWindow(long startMs, long durationMs, boolean opening) {
            long endMs = Math.min(durationMs, startMs + (opening ? FIRST_WINDOW_MS : WINDOW_MS));
            Long nextCachedStart = cache.higherKey(startMs);
            if (nextCachedStart != null) endMs = Math.min(endMs, nextCachedStart);
            return new Job(startMs, endMs, Math.max(0, startMs - CONTEXT_MS), Math.min(durationMs, endMs + CONTEXT_MS), opening);
        }

        private void extract(Job window) {
            try {
                AudioSubtitleClip clip = window.clip = new AudioSubtitleClip(audioChannels, snapshot, adTimeline);
                clip.start(item, dataSource, window.clipStartMs, window.clipEndMs, audio -> onExtracted(window, audio), error -> onExtractionFailed(window, error));
            } catch (IOException | RuntimeException error) {
                onExtractionFailed(window, error);
            }
        }

        private void onExtracted(Job window, File audio) {
            if (!isPending(window)) return;
            window.audio = audio;
            window.extractedAt = SystemClock.elapsedRealtime();
            if (job == window) transcribe(window, audio);
            scheduleUpdate(0);
        }

        private void onExtractionFailed(Job window, Exception error) {
            onWindowFailure(window, new WindowFailure("extract", SystemClock.elapsedRealtime() - window.startedAt, error));
        }

        private void transcribe(Job window, File audio) {
            submit(window, () -> {
                long startedAt = SystemClock.elapsedRealtime();
                try {
                    List<AudioWindowTranslation.Caption> source = translator.transcribe(audio, window.clipStartMs, window.clipEndMs, window.cancellation, window.opening,
                            () -> handler.post(() -> onUploadComplete(window)));
                    long elapsedMs = SystemClock.elapsedRealtime() - startedAt;
                    handler.post(() -> onTranscribed(window, source, elapsedMs));
                } catch (IOException | RuntimeException error) {
                    postFailure(window, "transcribe", startedAt, error);
                }
            });
        }

        private void onUploadComplete(Job window) {
            if (!isPending(window)) return;
            window.uploaded = true;
            if (job == window) scheduleUpdate(0);
        }

        private void onTranscribed(Job window, List<AudioWindowTranslation.Caption> source, long elapsedMs) {
            if (!isPending(window)) return;
            window.transcript = source;
            window.transcriptionMs = elapsedMs;
            if (job != window) return;
            translate(window, source);
            scheduleUpdate(0);
        }

        private void translate(Job window, List<AudioWindowTranslation.Caption> transcript) {
            CachedWindow previous = previousWindow(window.startMs);
            List<AudioWindowTranslation.Caption> captions = transcript.stream().filter(caption -> belongsToWindow(caption, window, previous)).toList();
            List<String> context = previous == null ? List.of() : previous.context();
            submit(window, () -> {
                long startedAt = SystemClock.elapsedRealtime();
                try {
                    List<AudioWindowTranslation.Caption> translated = window.opening
                            ? translator.translateOpening(captions, language, context, window.cancellation, caption -> handler.post(() -> onTranslatedCaption(window, caption)))
                            : translator.translate(captions, language, context, window.cancellation);
                    long elapsedMs = captions.isEmpty() ? 0 : SystemClock.elapsedRealtime() - startedAt;
                    handler.post(() -> publish(window, transcript, translated, elapsedMs));
                } catch (IOException | RuntimeException error) {
                    postFailure(window, "translate", startedAt, error);
                }
            });
        }

        private void onTranslatedCaption(Job window, AudioWindowTranslation.Caption caption) {
            if (!isCurrent(window)) return;
            window.translated.add(caption);
            scheduleUpdate(0);
        }

        private void submit(Job window, Runnable request) {
            window.task = new FutureTask<>(request, null);
            new Thread(window.task, "AudioSubtitleTranslation").start();
        }

        private void postFailure(Job window, String stage, long startedAt, Exception error) {
            WindowFailure failure = new WindowFailure(stage, SystemClock.elapsedRealtime() - startedAt, error);
            handler.post(() -> onWindowFailure(window, failure));
        }

        private void onWindowFailure(Job window, WindowFailure failure) {
            if (!isPending(window)) return;
            if (job == window) fail(window, failure);
            else window.failure = failure;
        }

        @Nullable
        private CachedWindow previousWindow(long startMs) {
            Map.Entry<Long, CachedWindow> previous = cache.lowerEntry(startMs);
            return previous != null && previous.getValue().endMs() == startMs ? previous.getValue() : null;
        }

        private void publish(Job window, List<AudioWindowTranslation.Caption> transcript, List<AudioWindowTranslation.Caption> captions, long translationMs) {
            if (!isCurrent(window)) return;
            List<String> source = transcript.stream().filter(caption -> caption.endMs() <= window.endMs).map(AudioWindowTranslation.Caption::text).toList();
            List<String> tail = List.copyOf(source.subList(Math.max(0, source.size() - 3), source.size()));
            long deferredStartMs = transcript.stream().filter(caption -> caption.startMs() < window.endMs && midpoint(caption) >= window.endMs)
                    .mapToLong(AudioWindowTranslation.Caption::startMs).min().orElse(Long.MAX_VALUE);
            CachedWindow completed = new CachedWindow(window.endMs, window.clipEndMs, captions, tail, deferredStartMs);
            cache.put(window.startMs, completed);
            trimCache(window.startMs);
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            advanceTo(Math.max(window.endMs, positionMs));
            Log.i(TAG, "provider=" + translator.service().name() + " mediaStartMs=" + window.startMs + " exportedMs=" + (window.extractedAt - window.startedAt)
                    + " translatedMs=" + (window.transcriptionMs + translationMs) + " playheadMs=" + positionMs
                    + " nextMediaMs=" + nextMs + " cues=" + captions.size() + " transcribedMs=" + window.transcriptionMs + " textTranslatedMs=" + translationMs);
            closeWindow();
            scheduleUpdate(0);
        }

        private boolean belongsToWindow(AudioWindowTranslation.Caption caption, Job window, @Nullable CachedWindow previous) {
            long middleMs = midpoint(caption);
            boolean startsInPreviousWindow = caption.endMs() > window.startMs && (first || previous != null && previous.deferredStartMs() <= middleMs);
            return middleMs < window.endMs && (middleMs >= window.startMs || startsInPreviousWindow);
        }

        private static long midpoint(AudioWindowTranslation.Caption caption) {
            return caption.startMs() + (caption.endMs() - caption.startMs()) / 2;
        }

        private void trimCache(long startMs) {
            if (cache.size() <= MAX_CACHED_WINDOWS) return;
            if (startMs - cache.firstKey() > cache.lastKey() - startMs) cache.pollFirstEntry();
            else cache.pollLastEntry();
        }

        private void advanceTo(long endMs) {
            nextMs = endMs;
            first = false;
        }

        private void fail(Job window, WindowFailure windowFailure) {
            if (!isCurrent(window)) return;
            Exception error = windowFailure.error();
            String failure = error instanceof ExportException export ? export.getErrorCodeName() : error.getClass().getSimpleName();
            Throwable cause = error.getCause();
            StackTraceElement[] origin = cause == null ? error.getStackTrace() : cause.getStackTrace();
            String location = origin.length == 0 ? "" : " origin=" + origin[0];
            Log.w(TAG, "provider=" + translator.service().name() + " mediaStartMs=" + window.startMs + " stage=" + windowFailure.stage()
                    + " failure=" + failure + " elapsedMs=" + windowFailure.elapsedMs() + location);
            close();
            failed.accept(SubtitleTranslationServices.errorMessage(error));
        }

        private boolean isCurrent(Job window) {
            return job == window && isPending(window);
        }

        private boolean isPending(Job window) {
            if (session != this || job != window && prepared != window) return false;
            if (usable()) return true;
            cancel();
            return false;
        }

        private void reset(long positionMs) {
            discardPreparedWindow();
            moveTo(positionMs);
        }

        private void moveTo(long positionMs) {
            closeWindow();
            if (!contains(prepared, positionMs)) discardPreparedWindow();
            first = true;
            nextMs = positionMs;
        }

        private void show(String text) {
            if (displayed.equals(text)) return;
            displayed = text;
            output.accept(text);
        }

        private void closeWindow() {
            if (job == null) return;
            Job previous = job;
            job = null;
            previous.close();
        }

        private void discardPreparedWindow() {
            if (prepared == null) return;
            Job previous = prepared;
            prepared = null;
            previous.close();
        }

        private void close() {
            session = null;
            player.removeListener(this);
            handler.removeCallbacks(tick);
            closeWindow();
            discardPreparedWindow();
            show("");
        }
    }

    @Nullable
    private static AudioWindowTranslation.Caption activeCaption(List<AudioWindowTranslation.Caption> captions, long positionMs,
                                                               @Nullable AudioWindowTranslation.Caption active) {
        for (AudioWindowTranslation.Caption caption : captions) {
            if (caption.startMs() <= positionMs && positionMs < caption.endMs()
                    && (active == null || caption.startMs() > active.startMs())) active = caption;
        }
        return active;
    }

    private record CachedWindow(long endMs, long clipEndMs, List<AudioWindowTranslation.Caption> captions, List<String> context, long deferredStartMs) {}

    private record WindowFailure(String stage, long elapsedMs, Exception error) {}

    private static final class Job {

        private final long startMs;
        private final long endMs;
        private final long clipStartMs;
        private final long clipEndMs;
        private final boolean opening;
        private final List<AudioWindowTranslation.Caption> translated = new ArrayList<>();
        private final TranslationCancellation cancellation = new TranslationCancellation();
        private final long startedAt = SystemClock.elapsedRealtime();
        private long extractedAt;
        private long transcriptionMs;
        private boolean uploaded;
        @Nullable private AudioSubtitleClip clip;
        @Nullable private File audio;
        @Nullable private List<AudioWindowTranslation.Caption> transcript;
        @Nullable private WindowFailure failure;
        @Nullable private FutureTask<Void> task;

        private Job(long startMs, long endMs, long clipStartMs, long clipEndMs, boolean opening) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.clipStartMs = clipStartMs;
            this.clipEndMs = clipEndMs;
            this.opening = opening;
        }

        private void close() {
            cancellation.cancel();
            if (task != null) task.cancel(true);
            if (clip != null) clip.close();
        }
    }
}
