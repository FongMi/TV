package com.fongmi.android.tv.player.subtitle;

import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.hls.HlsPlaybackTimeline;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.transformer.AudioClipReader;
import androidx.media3.transformer.ExportException;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.github.catvod.utils.RuntimeModule;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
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
    private static final long SPEECH_LOOKAHEAD_MS = 60_000;
    private static final long POLL_MS = 100;
    private static final int MAX_CACHED_WINDOWS = 256;

    @Nullable private final Call.Factory calls;
    @Nullable private final BooleanSupplier speechModuleAvailable;
    @Nullable private Session session;
    private long subtitleOffsetMs;

    public PrefetchedAudioSubtitleTranslation() {
        this(null, RuntimeModule.SILERO::isInstalled);
    }

    PrefetchedAudioSubtitleTranslation(@Nullable Call.Factory calls) {
        this(calls, null);
    }

    PrefetchedAudioSubtitleTranslation(@Nullable Call.Factory calls, @Nullable BooleanSupplier speechModuleAvailable) {
        this.calls = calls;
        this.speechModuleAvailable = speechModuleAvailable;
    }

    public boolean isRunning() {
        return session != null;
    }

    public boolean isSpeechDetectorAvailable() {
        return speechModuleAvailable != null && speechModuleAvailable.getAsBoolean();
    }

    public boolean isSpeechModuleMissing() {
        return session != null && supportsSpeechBoundaries(session.translator.service(), session.audioChannels) && !session.scanSpeech;
    }

    private boolean supportsSpeechBoundaries(Service service, int audioChannels) {
        return speechModuleAvailable != null && (service == Service.OPENAI || audioChannels == 1 || audioChannels == 2);
    }

    public void setSubtitleOffsetMs(long offsetMs) {
        if (subtitleOffsetMs == offsetMs) return;
        subtitleOffsetMs = offsetMs;
        if (session != null) session.onSubtitleOffsetChanged();
    }

    public boolean start(Player player, MediaItem item, DataSource.Factory dataSource, TrackSelectionOverride audioTrack, Config config, String sourceLanguage,
                         String language, BooleanSupplier current, Consumer<String> output, Runnable stopped, IntConsumer failed) {
        int audioChannels = audioTrack.mediaTrackGroup.getFormat(audioTrack.trackIndices.get(0)).channelCount;
        boolean scanSpeech = supportsSpeechBoundaries(config.service(), audioChannels) && isSpeechDetectorAvailable();
        if (config.service() == Service.OPENAI && !scanSpeech) {
            failed.accept(R.string.audio_translation_install_silero);
            return false;
        }
        Session next = new Session(player, item, dataSource, audioTrack, audioChannels, new AudioWindowTranslation(config, calls, sourceLanguage), language, current, output, stopped, failed, scanSpeech);
        cancel();
        session = next;
        player.addListener(next);
        next.scheduleUpdate(0);
        return true;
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
        private final HlsPlaybackTimeline hlsTimeline;
        @Nullable private final File speechCacheDir;
        private final TrackSelectionOverride audioTrack;
        private final int audioChannels;
        private final boolean scanSpeech;
        private final AudioWindowTranslation translator;
        private final String language;
        private final BooleanSupplier current;
        private final Consumer<String> output;
        private final Runnable stopped;
        private final IntConsumer failed;
        private final Handler handler;
        private final Runnable tick = this::update;
        private final TreeMap<Long, CachedWindow> cache = new TreeMap<>();
        private final Map<Long, SpeechAudioWindows.Window> scanned = new HashMap<>();
        @Nullable private Job job;
        @Nullable private Job prepared;
        @Nullable private SpeechScan scan;
        @Nullable private WindowFailure scanFailure;
        private long scannedThroughMs;
        private long scanClipEndMs;
        private long nextMs;
        private boolean first = true;
        private boolean offsetChanged;
        private String displayed = "";

        private Session(Player player, MediaItem item, DataSource.Factory dataSource, TrackSelectionOverride audioTrack, int audioChannels, AudioWindowTranslation translator, String language,
                        BooleanSupplier current, Consumer<String> output, Runnable stopped, IntConsumer failed, boolean scanSpeech) {
            this.player = player;
            this.item = item;
            this.dataSource = dataSource;
            hlsTimeline = new HlsPlaybackTimeline(player, item);
            this.speechCacheDir = scanSpeech ? App.get().getCacheDir() : null;
            this.audioTrack = audioTrack;
            this.audioChannels = audioChannels;
            this.scanSpeech = scanSpeech;
            this.translator = translator;
            this.language = language;
            this.current = current;
            this.output = output;
            this.stopped = stopped;
            this.failed = failed;
            handler = new Handler(player.getApplicationLooper());
            nextMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            scannedThroughMs = nextMs;
        }

        @Override
        public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
            if (session != this || (reason != Player.DISCONTINUITY_REASON_SEEK && reason != Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) return;
            if (oldPosition.positionMs == newPosition.positionMs) return;
            long positionMs = Math.max(0, subtitlePositionMs(newPosition.positionMs));
            if (scanSpeech || !contains(job, positionMs)) moveTo(positionMs);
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
            if (session != this || !usable()) return;
            switch (hlsTimeline.update(timeline, Util.msToUs(audioHorizonMs()))) {
                case INVALIDATED -> {
                    cache.clear();
                    show("");
                    restartAt(player.getCurrentPosition());
                }
                case UNAVAILABLE -> {
                    close();
                    failed.accept(R.string.content_translation_failed);
                }
            }
        }

        private long audioHorizonMs() {
            long endMs = Math.max(nextMs, subtitlePositionMs(player.getCurrentPosition()));
            endMs = Math.max(endMs, scanClipEndMs);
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
            boolean prefetch = playing || scanSpeech;
            long durationMs = player.getDuration();
            prepareCurrentWindows(sourcePositionMs, durationMs, prefetch);
            if (session != this) return;
            String text = activeText(subtitlePositionMs);
            if (reportDueFailure(sourcePositionMs, text)) return;
            if (job == null || job.failure == null) prefetchFollowingWindows(sourcePositionMs, durationMs, prefetch);
            if (session != this) return;
            show(text);
            if (session == this && playing) scheduleUpdate(POLL_MS);
        }

        private void prepareCurrentWindows(long positionMs, long durationMs, boolean prefetch) {
            if (scanSpeech) expireCurrentSpeechWindow(positionMs);
            if (job != null || !first && !prefetch) return;
            if (!scanSpeech && positionMs - nextMs >= WINDOW_MS) reset(positionMs);
            prepareWindows(positionMs, durationMs, prefetch);
        }

        private boolean reportDueFailure(long positionMs, String text) {
            WindowFailure failure = job != null && job.failure != null ? job.failure : scanFailure;
            if (failure == null || failure.startMs() > positionMs || !text.isEmpty() || windowAt(positionMs) != null) return false;
            reportFailure(failure);
            return true;
        }

        private void prefetchFollowingWindows(long positionMs, long durationMs, boolean prefetch) {
            if (scanSpeech) scanAhead(positionMs, durationMs);
            if (session != this || !prefetch || job == null || job.task == null) return;
            if (prepared == null) prepareFollowingWindow(positionMs, durationMs);
            if (job.uploaded && prepared != null && prepared.hasAudio() && prepared.task == null && !prepared.hasExpired(positionMs)) transcribe(prepared);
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

        private void prepareWindows(long positionMs, long durationMs, boolean prefetch) {
            while (nextMs < durationMs && nextMs <= positionMs + lookaheadMs()) {
                CachedWindow hit = windowAt(nextMs);
                if (hit == null) {
                    if (scanSpeech && discardExpiredSpeechWindow(positionMs)) continue;
                    startCurrentWindow(durationMs);
                    return;
                }
                if (hit.silent()) skipSpeechWindow(hit.endMs());
                else advanceTo(hit.endMs());
                if (!prefetch) return;
            }
        }

        private void expireCurrentSpeechWindow(long positionMs) {
            if (job == null || job.failure != null || !job.hasExpired(positionMs)) return;
            skipSpeechWindow(job.endMs);
            closeWindow();
        }

        private boolean discardExpiredSpeechWindow(long positionMs) {
            if (contains(prepared, nextMs) && prepared.failure == null && prepared.hasExpired(positionMs)) {
                skipSpeechWindow(prepared.endMs);
                discardPreparedWindow();
                return true;
            }
            SpeechAudioWindows.Window window = scanned.get(nextMs);
            if (window == null || window.clipEndMs() > positionMs) return false;
            scanned.remove(nextMs);
            skipSpeechWindow(window.endMs());
            return true;
        }

        private void skipSpeechWindow(long endMs) {
            nextMs = endMs;
            first = true;
        }

        private long lookaheadMs() {
            return scanSpeech ? SPEECH_LOOKAHEAD_MS : LOOKAHEAD_MS;
        }

        private void scanAhead(long positionMs, long durationMs) {
            if (scan != null || scanFailure != null) return;
            long startMs = Math.max(nextMs, scannedThroughMs);
            for (CachedWindow hit = windowAt(startMs); hit != null; hit = windowAt(startMs)) startMs = hit.endMs();
            long endMs = Math.min(durationMs, positionMs + SPEECH_LOOKAHEAD_MS);
            Long nextCachedStart = cache.higherKey(startMs);
            if (nextCachedStart != null) endMs = Math.min(endMs, nextCachedStart);
            if (startMs >= endMs || startMs > nextMs && endMs < durationMs && endMs - startMs < WINDOW_MS) return;
            startSpeechScan(startMs, endMs, durationMs);
        }

        private void startSpeechScan(long startMs, long endMs, long durationMs) {
            long clipStartMs = Math.max(0, startMs - CONTEXT_MS);
            scannedThroughMs = startMs;
            scanClipEndMs = Math.min(durationMs, endMs + CONTEXT_MS);
            long startedAt = SystemClock.elapsedRealtime();
            try {
                SpeechScan source = new SpeechScan(createClipReader(), new SpeechDetector());
                scan = source;
                source.detector().start();
                readSpeechWindows(source, clipStartMs, startMs, endMs, startedAt);
            } catch (IOException | RuntimeException error) {
                onScanFailure(scan, startedAt, error);
            }
        }

        private void readSpeechWindows(SpeechScan source, long clipStartMs, long startMs, long endMs, long startedAt) {
            Consumer<Exception> onError = error -> handler.post(() -> onScanFailure(source, startedAt, error));
            SpeechAudioWindows windows = new SpeechAudioWindows(clipStartMs, startMs, endMs, scanClipEndMs, first && startMs == nextMs,
                    FIRST_WINDOW_MS, WINDOW_MS, CONTEXT_MS, source.detector(), window -> handler.post(() -> onSpeechWindow(source, window, startedAt)), onError);
            source.reader().readPcm(item, clipStartMs, scanClipEndMs, windows, () -> finishSpeechScan(source, windows, onError), onError::accept);
        }

        private void finishSpeechScan(SpeechScan source, SpeechAudioWindows windows, Consumer<Exception> onError) {
            try {
                windows.finish();
                handler.post(() -> onScanComplete(source));
            } catch (IOException | RuntimeException error) {
                onError.accept(error);
            }
        }

        private void onSpeechWindow(SpeechScan source, SpeechAudioWindows.Window window, long scanStartedAt) {
            if (source != scan || !usable()) return;
            scannedThroughMs = window.endMs();
            boolean silent = window.isSilent();
            if (silent) cacheWindow(window.startMs(), CachedWindow.silence(window.endMs()));
            else scanned.put(window.startMs(), window);
            Log.i(TAG, "speechWindowMs=" + window.startMs() + "-" + window.endMs() + " silent=" + silent
                    + " decodedMs=" + (SystemClock.elapsedRealtime() - scanStartedAt));
            scheduleUpdate(0);
        }

        private void onScanComplete(SpeechScan source) {
            if (source != scan) return;
            closeScan();
            scheduleUpdate(0);
        }

        private void onScanFailure(@Nullable SpeechScan source, long startedAt, Exception error) {
            if (source != scan || session != this) return;
            closeScan();
            scanFailure = new WindowFailure(scannedThroughMs, "scan", SystemClock.elapsedRealtime() - startedAt, error);
            scheduleUpdate(0);
        }

        private void startCurrentWindow(long durationMs) {
            if (contains(prepared, nextMs)) {
                Job window = prepared;
                prepared = null;
                job = window;
                if (window.failure != null) return;
                if (window.transcript != null) translate(window);
                else if (window.hasAudio() && window.task == null) transcribe(window);
                return;
            }
            discardPreparedWindow();
            if (scanSpeech) {
                job = takeSpeechWindow(nextMs, first);
                if (job != null) transcribe(job);
                return;
            }
            job = createWindow(nextMs, durationMs, first);
            extract(job);
        }

        private void prepareFollowingWindow(long positionMs, long durationMs) {
            long startMs = scanSpeech ? nextSpeechWindowStart(job.endMs) : Math.max(job.endMs, positionMs);
            if (startMs >= durationMs || startMs > positionMs + lookaheadMs() || windowAt(startMs) != null) return;
            if (scanSpeech) {
                prepared = takeSpeechWindow(startMs, false);
                return;
            }
            prepared = createWindow(startMs, durationMs, false);
            extract(prepared);
        }

        private long nextSpeechWindowStart(long startMs) {
            for (CachedWindow window = windowAt(startMs); window != null && window.silent(); window = windowAt(startMs)) startMs = window.endMs();
            return startMs;
        }

        @Nullable
        private Job takeSpeechWindow(long startMs, boolean opening) {
            SpeechAudioWindows.Window ready = scanned.remove(startMs);
            if (ready == null) return null;
            Job window = new Job(ready.startMs(), ready.endMs(), ready.clipStartMs(), ready.clipEndMs(), opening, ready);
            window.extractedAt = window.startedAt;
            return window;
        }

        private void scheduleUpdate(long delayMs) {
            handler.removeCallbacks(tick);
            handler.postDelayed(tick, delayMs);
        }

        private String activeText(long positionMs) {
            AudioWindowTranslation.Caption latest = job == null ? null : latestStartedCaption(job.translated, positionMs, null);
            long maxWindowMs = scanSpeech ? WINDOW_MS + SpeechAudioWindows.MIN_TAIL_MS : WINDOW_MS;
            var nearby = cache.subMap(positionMs - maxWindowMs - CONTEXT_MS, true, positionMs + CONTEXT_MS, true);
            for (CachedWindow window : nearby.values()) latest = latestStartedCaption(window.captions(), positionMs, latest);
            return latest != null && positionMs < latest.endMs() ? latest.text() : "";
        }

        private Job createWindow(long startMs, long durationMs, boolean opening) {
            long endMs = Math.min(durationMs, startMs + (opening ? FIRST_WINDOW_MS : WINDOW_MS));
            Long nextCachedStart = cache.higherKey(startMs);
            if (nextCachedStart != null) endMs = Math.min(endMs, nextCachedStart);
            return new Job(startMs, endMs, Math.max(0, startMs - CONTEXT_MS), Math.min(durationMs, endMs + CONTEXT_MS), opening, null);
        }

        private AudioClipReader createClipReader() throws IOException {
            int bitrate = audioChannels == 1 || audioChannels == 2 ? 64_000 : C.LENGTH_UNSET;
            MediaSource.Factory factory = hlsTimeline.createMediaSourceFactory(dataSource, () -> ExoMediaSourceFactory.createAudioClipSourceFactory(dataSource));
            return new AudioClipReader(App.get(), factory, SpeechAudioWindows.SAMPLE_RATE, bitrate, audioTrack);
        }

        private void extract(Job window) {
            try {
                AudioClipReader clip = window.clip = createClipReader();
                clip.export(item, window.clipStartMs, window.clipEndMs, audio -> onExtracted(window, audio), error -> onExtractionFailed(window, error));
            } catch (IOException | RuntimeException error) {
                onExtractionFailed(window, error);
            }
        }

        private void onExtracted(Job window, File audio) {
            if (!isPending(window)) return;
            window.audio = audio;
            window.extractedAt = SystemClock.elapsedRealtime();
            if (job == window) transcribe(window);
            scheduleUpdate(0);
        }

        private void onExtractionFailed(Job window, Exception error) {
            onWindowFailure(window, new WindowFailure(window.startMs, "extract", SystemClock.elapsedRealtime() - window.startedAt, error));
        }

        private void transcribe(Job window) {
            submit(window, () -> transcribeWindow(window));
        }

        private void transcribeWindow(Job window) {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                List<AudioWindowTranslation.Caption> source = readTranscript(window);
                long elapsedMs = SystemClock.elapsedRealtime() - startedAt;
                handler.post(() -> onTranscribed(window, source, elapsedMs));
            } catch (IOException | RuntimeException error) {
                postFailure(window, "transcribe", startedAt, error);
            }
        }

        private List<AudioWindowTranslation.Caption> readTranscript(Job window) throws IOException {
            Runnable uploaded = () -> handler.post(() -> onUploadComplete(window));
            var speech = window.speech;
            if (speech == null) return translator.transcribe(Objects.requireNonNull(window.audio), window.clipStartMs, window.clipEndMs, window.cancellation, window.opening, uploaded);
            return translator.transcribe(Objects.requireNonNull(speech.audio()), Objects.requireNonNull(speechCacheDir), window.clipStartMs, window.clipEndMs,
                    Objects.requireNonNull(speech.alignment()), window.cancellation, window.opening, uploaded);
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
            translate(window);
            if (job == window && prepared != null) translate(prepared);
            scheduleUpdate(0);
        }

        private void translate(Job window) {
            List<AudioWindowTranslation.Caption> source = window.transcript;
            if (source == null || window.context != null || window.failure != null) return;
            if (scanSpeech && window.hasExpired(subtitlePositionMs(player.getCurrentPosition()))) return;
            WindowContext previous = previousContext(window);
            if (previous == null) return;
            boolean includeLeadingCaption = window == job && first;
            List<AudioWindowTranslation.Caption> captions = source.stream().filter(caption -> belongsToWindow(caption, window, previous, includeLeadingCaption)).toList();
            window.context = WindowContext.from(source, captions, window.endMs);
            submit(window, () -> translateWindow(window, captions, previous));
        }

        private void translateWindow(Job window, List<AudioWindowTranslation.Caption> captions, WindowContext previous) {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                List<AudioWindowTranslation.Caption> translated = window.opening
                        ? translator.translateOpening(captions, language, previous.lines(), window.cancellation, caption -> handler.post(() -> onTranslatedCaption(window, caption)))
                        : translator.translate(captions, language, previous.lines(), window.cancellation);
                long elapsedMs = captions.isEmpty() ? 0 : SystemClock.elapsedRealtime() - startedAt;
                handler.post(() -> publish(window, translated, elapsedMs));
            } catch (IOException | RuntimeException error) {
                postFailure(window, "translate", startedAt, error);
            }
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
            WindowFailure failure = new WindowFailure(window.startMs, stage, SystemClock.elapsedRealtime() - startedAt, error);
            handler.post(() -> onWindowFailure(window, failure));
        }

        private void onWindowFailure(Job window, WindowFailure failure) {
            if (!isPending(window)) return;
            window.failure = failure;
            if (job == window) scheduleUpdate(0);
        }

        @Nullable
        private WindowContext previousContext(Job window) {
            if (window == prepared && job != null && job.endMs == window.startMs) return job.context;
            Map.Entry<Long, CachedWindow> previous = cache.lowerEntry(window.startMs);
            return previous != null && previous.getValue().endMs() == window.startMs ? previous.getValue().context() : WindowContext.EMPTY;
        }

        private void publish(Job window, List<AudioWindowTranslation.Caption> captions, long translationMs) {
            if (!isPending(window)) return;
            cacheWindow(window.startMs, new CachedWindow(window.endMs, window.clipEndMs, captions, Objects.requireNonNull(window.context), false));
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            if (job == window) {
                advanceTo(scanSpeech ? window.endMs : Math.max(window.endMs, positionMs));
                closeWindow();
            } else {
                discardPreparedWindow();
            }
            Log.i(TAG, "provider=" + translator.service().name() + " mediaStartMs=" + window.startMs + " exportedMs=" + (window.extractedAt - window.startedAt)
                    + " translatedMs=" + (window.transcriptionMs + translationMs) + " playheadMs=" + positionMs
                    + " nextMediaMs=" + nextMs + " cues=" + captions.size() + " transcribedMs=" + window.transcriptionMs + " textTranslatedMs=" + translationMs);
            scheduleUpdate(0);
        }

        private boolean belongsToWindow(AudioWindowTranslation.Caption caption, Job window, WindowContext previous, boolean includeLeadingCaption) {
            long middleMs = midpoint(caption);
            boolean startsInPreviousWindow = caption.endMs() > window.startMs && (includeLeadingCaption || previous.deferredStartMs() <= middleMs);
            return middleMs < window.endMs && (middleMs >= window.startMs || startsInPreviousWindow);
        }

        private void cacheWindow(long startMs, CachedWindow window) {
            cache.put(startMs, window);
            if (cache.size() <= MAX_CACHED_WINDOWS) return;
            if (startMs - cache.firstKey() > cache.lastKey() - startMs) cache.pollFirstEntry();
            else cache.pollLastEntry();
        }

        private void advanceTo(long endMs) {
            nextMs = endMs;
            first = false;
        }

        private void reportFailure(WindowFailure windowFailure) {
            Exception error = windowFailure.error();
            String failure = error instanceof ExportException export ? export.getErrorCodeName() : error.getClass().getSimpleName();
            Throwable cause = error.getCause();
            StackTraceElement[] origin = cause == null ? error.getStackTrace() : cause.getStackTrace();
            String location = origin.length == 0 ? "" : " origin=" + origin[0];
            Log.w(TAG, "provider=" + translator.service().name() + " mediaStartMs=" + windowFailure.startMs() + " stage=" + windowFailure.stage()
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
            if (scanSpeech || !contains(prepared, positionMs) || prepared.context != null) discardPreparedWindow();
            discardSpeechWindows();
            scannedThroughMs = positionMs;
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

        private void closeScan() {
            if (scan == null) return;
            SpeechScan previous = scan;
            scan = null;
            previous.close();
        }

        private void discardSpeechWindows() {
            closeScan();
            scanFailure = null;
            scanned.clear();
            scanClipEndMs = 0;
        }

        private void close() {
            session = null;
            player.removeListener(this);
            handler.removeCallbacks(tick);
            closeWindow();
            discardPreparedWindow();
            discardSpeechWindows();
            show("");
        }
    }

    private record SpeechScan(AudioClipReader reader, SpeechDetector detector) {

        void close() {
            detector.close();
            reader.close();
        }
    }

    @Nullable
    private static AudioWindowTranslation.Caption latestStartedCaption(List<AudioWindowTranslation.Caption> captions, long positionMs,
                                                                       @Nullable AudioWindowTranslation.Caption latest) {
        for (AudioWindowTranslation.Caption caption : captions) if (caption.startMs() <= positionMs && (latest == null || caption.startMs() >= latest.startMs())) latest = caption;
        return latest;
    }

    private static long midpoint(AudioWindowTranslation.Caption caption) {
        return caption.startMs() + (caption.endMs() - caption.startMs()) / 2;
    }

    private record CachedWindow(long endMs, long clipEndMs, List<AudioWindowTranslation.Caption> captions, WindowContext context, boolean silent) {

        private static CachedWindow silence(long endMs) {
            return new CachedWindow(endMs, endMs, List.of(), WindowContext.EMPTY, true);
        }
    }

    private record WindowContext(List<String> lines, long deferredStartMs) {

        private static final WindowContext EMPTY = new WindowContext(List.of(), Long.MAX_VALUE);

        private static WindowContext from(List<AudioWindowTranslation.Caption> transcript, List<AudioWindowTranslation.Caption> owned, long endMs) {
            List<String> tail = owned.subList(Math.max(0, owned.size() - 3), owned.size()).stream().map(AudioWindowTranslation.Caption::text).toList();
            long deferredStartMs = transcript.stream().filter(caption -> caption.startMs() < endMs && midpoint(caption) >= endMs)
                    .mapToLong(AudioWindowTranslation.Caption::startMs).min().orElse(Long.MAX_VALUE);
            return new WindowContext(tail, deferredStartMs);
        }
    }

    private record WindowFailure(long startMs, String stage, long elapsedMs, Exception error) {}

    private static final class Job {

        private final long startMs;
        private final long endMs;
        private final long clipStartMs;
        private final long clipEndMs;
        private final boolean opening;
        @Nullable private final SpeechAudioWindows.Window speech;
        private final List<AudioWindowTranslation.Caption> translated = new ArrayList<>();
        private final TranslationCancellation cancellation = new TranslationCancellation();
        private final long startedAt = SystemClock.elapsedRealtime();
        private long extractedAt;
        private long transcriptionMs;
        private boolean uploaded;
        @Nullable private AudioClipReader clip;
        @Nullable private File audio;
        @Nullable private List<AudioWindowTranslation.Caption> transcript;
        @Nullable private WindowContext context;
        @Nullable private WindowFailure failure;
        @Nullable private FutureTask<Void> task;

        private Job(long startMs, long endMs, long clipStartMs, long clipEndMs, boolean opening, @Nullable SpeechAudioWindows.Window speech) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.clipStartMs = clipStartMs;
            this.clipEndMs = clipEndMs;
            this.opening = opening;
            this.speech = speech;
        }

        private boolean hasAudio() {
            return speech != null || audio != null;
        }

        private boolean hasExpired(long positionMs) {
            return positionMs >= clipEndMs;
        }

        private void close() {
            cancellation.cancel();
            if (task != null) task.cancel(true);
            if (clip != null) clip.close();
        }
    }
}
