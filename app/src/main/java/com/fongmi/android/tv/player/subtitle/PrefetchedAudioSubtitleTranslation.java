package com.fongmi.android.tv.player.subtitle;

import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.util.Util;
import androidx.media3.datasource.DataSource;
import androidx.media3.exoplayer.hls.HlsPlaybackTimeline;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.extractor.mkv.MatroskaExtractor.CueIndex;
import androidx.media3.transformer.AudioClipReader;
import androidx.media3.transformer.ExportException;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.TranslationFailureStreak;
import com.fongmi.android.tv.player.exo.ExoMediaSourceFactory;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.github.catvod.utils.RuntimeModule;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.FutureTask;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import okhttp3.Call;

public final class PrefetchedAudioSubtitleTranslation {

    private static final String TAG = "AudioSubtitlePrefetch";
    private static final long FIRST_WINDOW_MS = 6_000;
    private static final long WINDOW_MS = 12_000;
    private static final long BUFFERED_WINDOW_MS = 18_000;
    private static final long CLOUDFLARE_MIN_FOLLOWING_WINDOW_MS = 10_000;
    private static final long CONTEXT_MS = 1_500;
    private static final long LOOKAHEAD_MS = 18_000;
    private static final long SPEECH_LOOKAHEAD_MS = 60_000;
    private static final long INITIAL_CLOUDFLARE_PROCESSING_MS = 10_000;
    private static final long CLOUDFLARE_LEAD_RESERVE_MS = 4_000;
    private static final long POLL_MS = 100;
    private static final long RETRY_SUBTITLE_LEAD_MS = 750;
    private static final int MAX_CACHED_WINDOWS = 256;

    @Nullable private final Call.Factory calls;
    @Nullable private final BooleanSupplier speechModuleAvailable;
    @Nullable private CueIndex playbackCueIndex;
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

    @Nullable
    public Integer activeRouteIndex() {
        return session == null ? null : session.active.index;
    }

    public boolean isSpeechDetectorAvailable() {
        return speechModuleAvailable != null && speechModuleAvailable.getAsBoolean();
    }

    public boolean isSpeechModuleMissing() {
        return session != null && supportsSpeechBoundaries(session.active.translator.service(), session.audioChannels) && !session.scanSpeech;
    }

    private boolean supportsSpeechBoundaries(Service service, int audioChannels) {
        return speechModuleAvailable != null && (AudioWindowTranslation.requiresSpeechSegments(service) || audioChannels == 1 || audioChannels == 2);
    }

    public void setSubtitleOffsetMs(long offsetMs) {
        if (subtitleOffsetMs == offsetMs) return;
        subtitleOffsetMs = offsetMs;
        if (session != null) session.onSubtitleOffsetChanged();
    }

    public void resetCueIndex() {
        playbackCueIndex = null;
    }

    public record Route(int index, Config config, String sourceLanguage) {
    }

    public boolean start(Player player, MediaItem item, DataSource.Factory dataSource, TrackSelectionOverride audioTrack, List<Route> routes,
                         String language, BooleanSupplier current, Consumer<String> output, Runnable stopped, BiConsumer<Integer, Integer> failed) {
        Route first = routes.get(0);
        Format format = audioTrack.mediaTrackGroup.getFormat(audioTrack.trackIndices.get(0));
        int audioChannels = format.channelCount;
        boolean scanSpeech = supportsSpeechBoundaries(first.config().service(), audioChannels) && isSpeechDetectorAvailable();
        if (AudioWindowTranslation.requiresSpeechSegments(first.config().service()) && !scanSpeech) {
            failed.accept(first.index(), R.string.audio_translation_install_silero);
            return false;
        }
        List<Provider> providers = compatibleProviders(routes, audioChannels, scanSpeech);
        MediaItem clipItem = resolveClipItem(player, item, format);
        Session next = new Session(player, clipItem, dataSource, audioTrack, audioChannels, providers, language, current, output, stopped, failed, scanSpeech);
        cancel();
        session = next;
        player.addListener(next);
        next.scheduleUpdate(0);
        return true;
    }

    static MediaItem resolveClipItem(Player player, MediaItem item, Format format) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        if (local == null || !MimeTypes.isMatroska(format.containerMimeType)) return item;
        if (!isHttpSource(local.uri)) return item;
        if (!TextUtils.isEmpty(local.mimeType) && !MimeTypes.APPLICATION_OCTET_STREAM.equals(local.mimeType)) return item;
        if (Util.inferContentType(local.uri) != C.CONTENT_TYPE_OTHER || player.getCurrentManifest() != null) return item;
        return item.buildUpon().setMimeType(format.containerMimeType).build();
    }

    @Nullable
    private CueIndex getPlaybackCueIndex(MediaItem item) {
        MediaItem.LocalConfiguration local = item.localConfiguration;
        if (local == null || !isHttpSource(local.uri)) return null;
        Uri uri = local.uri;
        if (playbackCueIndex == null || !playbackCueIndex.uri.equals(uri)) playbackCueIndex = new CueIndex(uri);
        return playbackCueIndex;
    }

    private static boolean isHttpSource(Uri uri) {
        String scheme = uri.getScheme();
        return "http".equals(scheme) || "https".equals(scheme);
    }

    private List<Provider> compatibleProviders(List<Route> routes, int audioChannels, boolean scanSpeech) {
        List<Provider> providers = new ArrayList<>();
        for (Route route : routes) {
            Service service = route.config().service();
            if (AudioWindowTranslation.requiresSpeechSegments(service) && !scanSpeech || scanSpeech && !supportsSpeechBoundaries(service, audioChannels)) break;
            providers.add(new Provider(route.index(), new AudioWindowTranslation(route.config(), calls, route.sourceLanguage())));
        }
        return providers;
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
        @Nullable private final CueIndex cueIndex;
        @Nullable private final File speechCacheDir;
        private final TrackSelectionOverride audioTrack;
        private final int audioChannels;
        private final boolean scanSpeech;
        private final List<Provider> providers;
        private final String language;
        private final BooleanSupplier current;
        private final Consumer<String> output;
        private final Runnable stopped;
        private final BiConsumer<Integer, Integer> failed;
        private final Handler handler;
        private final Runnable tick = this::update;
        private final TreeMap<Long, CachedWindow> cache = new TreeMap<>();
        private final TreeMap<Long, SpeechAudioWindows.Window> scanned = new TreeMap<>();
        @Nullable private Job job;
        @Nullable private Job prepared;
        @Nullable private SpeechScan scan;
        @Nullable private WindowFailure scanFailure;
        private long scannedThroughMs;
        private long scanClipEndMs;
        private long nextMs;
        private boolean first = true;
        private Provider active;
        private boolean offsetChanged;
        private String displayed = "";

        private Session(Player player, MediaItem item, DataSource.Factory dataSource, TrackSelectionOverride audioTrack, int audioChannels, List<Provider> providers,
                        String language, BooleanSupplier current, Consumer<String> output, Runnable stopped, BiConsumer<Integer, Integer> failed, boolean scanSpeech) {
            this.player = player;
            this.item = item;
            this.dataSource = dataSource;
            hlsTimeline = new HlsPlaybackTimeline(player, item);
            cueIndex = getPlaybackCueIndex(item);
            this.speechCacheDir = scanSpeech ? App.get().getCacheDir() : null;
            this.audioTrack = audioTrack;
            this.audioChannels = audioChannels;
            this.scanSpeech = scanSpeech;
            this.providers = providers;
            active = providers.get(0);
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
            boolean reused = scanSpeech ? reuseSpeechWindow(positionMs) : contains(job, positionMs);
            if (!reused) moveTo(positionMs);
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
                    fail(R.string.content_translation_failed, false);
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
            else if (events.containsAny(Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) scheduleUpdate(0);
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
            retryRateLimitedWindow(subtitlePositionMs);
            if (job != null && job.canStartTranscription()) transcribe(job);
            String text = activeText(subtitlePositionMs);
            if (handleDueFailure(sourcePositionMs, text)) return;
            if (job == null || job.failure == null) prefetchFollowingWindows(sourcePositionMs, durationMs, prefetch);
            if (session != this) return;
            show(text);
            if (session != this) return;
            if (playing) scheduleUpdate(POLL_MS);
            else if (job != null && job.retryAtMs >= 0) scheduleUpdate(Math.max(0, job.retryAtMs - SystemClock.elapsedRealtime()));
        }

        private void prepareCurrentWindows(long positionMs, long durationMs, boolean prefetch) {
            if (scanSpeech) expireCurrentSpeechWindow(positionMs);
            if (job != null || !first && !prefetch) return;
            if (!scanSpeech && positionMs - nextMs >= WINDOW_MS) reset(positionMs);
            prepareWindows(positionMs, durationMs, prefetch);
        }

        private boolean handleDueFailure(long positionMs, String text) {
            Job window = job;
            WindowFailure failure = window != null && window.failure != null ? window.failure : scanFailure;
            if (failure == null || failure.startMs() > positionMs || !text.isEmpty() || windowAt(positionMs) != null) return false;
            boolean providerFailed = window != null && window.failure == failure && window.provider != null;
            boolean skipWindow = providerFailed && !window.providerExhausted;
            if (providerFailed && window.providerExhausted && switchProvider(window, failure)) return true;
            logFailure(window, failure, skipWindow);
            if (skipWindow) {
                skipFailedWindow(window, positionMs);
            } else {
                fail(SubtitleTranslationServices.errorMessage(failure.error()), providerFailed);
            }
            return true;
        }

        private void skipFailedWindow(Job window, long positionMs) {
            skipWindow(scanSpeech ? window.endMs : Math.max(window.endMs, positionMs));
            closeWindow();
            show("");
            scheduleUpdate(0);
        }

        private void prefetchFollowingWindows(long positionMs, long durationMs, boolean prefetch) {
            if (scanSpeech) scanAhead(positionMs, durationMs);
            Job current = job;
            if (session != this || !prefetch || current == null || current.task == null) return;
            if (prepared == null) prepareFollowingWindow(positionMs, durationMs);
            if (canTranscribePrepared(current) && current.firstUploadMs >= 0 && prepared != null && prepared.canStartTranscription() && !prepared.hasExpired(positionMs)) transcribe(prepared);
        }

        private boolean canTranscribePrepared(Job current) {
            return current.provider == active && active.available() && preferredProvider() == active;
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
                if (hit.silent()) skipWindow(hit.endMs());
                else advanceTo(hit.endMs());
                if (!prefetch) return;
            }
        }

        private void expireCurrentSpeechWindow(long positionMs) {
            if (job == null || job.failure != null || !job.hasExpired(positionMs)) return;
            skipWindow(job.endMs);
            closeWindow();
        }

        private boolean discardExpiredSpeechWindow(long positionMs) {
            if (contains(prepared, nextMs) && prepared.failure == null && prepared.hasExpired(positionMs)) {
                skipWindow(prepared.endMs);
                discardPreparedWindow();
                return true;
            }
            SpeechAudioWindows.Window window = scanned.get(nextMs);
            if (window == null || window.clipEndMs() > positionMs) return false;
            scanned.remove(nextMs);
            skipWindow(window.endMs());
            return true;
        }

        private void skipWindow(long endMs) {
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
            startSpeechScan(startMs, endMs, durationMs, followingWindowMs(positionMs));
        }

        private void startSpeechScan(long startMs, long endMs, long durationMs, long windowMs) {
            long clipStartMs = Math.max(0, startMs - CONTEXT_MS);
            scannedThroughMs = startMs;
            scanClipEndMs = Math.min(durationMs, endMs + CONTEXT_MS);
            long startedAt = SystemClock.elapsedRealtime();
            try {
                SpeechScan source = new SpeechScan(createClipReader(), new SpeechDetector());
                scan = source;
                source.detector().start();
                readSpeechWindows(source, clipStartMs, startMs, endMs, startedAt, windowMs);
            } catch (IOException | RuntimeException error) {
                onScanFailure(scan, startedAt, error);
            }
        }

        private void readSpeechWindows(SpeechScan source, long clipStartMs, long startMs, long endMs, long startedAt, long windowMs) {
            Consumer<Exception> onError = error -> handler.post(() -> onScanFailure(source, startedAt, error));
            Service service = active.translator.service();
            long minimumWindowMs = service == Service.CLOUDFLARE ? CLOUDFLARE_MIN_FOLLOWING_WINDOW_MS : SpeechAudioWindows.MIN_FOLLOWING_WINDOW_MS;
            SpeechAudioWindows windows = new SpeechAudioWindows(clipStartMs, startMs, endMs, scanClipEndMs, first && startMs == nextMs,
                    FIRST_WINDOW_MS, windowMs, minimumWindowMs, CONTEXT_MS, AudioWindowTranslation.requiresSpeechSegments(service), source.detector(),
                    window -> handler.post(() -> onSpeechWindow(source, window, startedAt)), onError);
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
                if (window.failure != null) onWindowFailure(window, window.failure);
                else if (window.transcript != null) translate(window);
                return;
            }
            discardPreparedWindow();
            if (scanSpeech) {
                job = takeSpeechWindow(nextMs, first);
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
            return ready == null ? null : createSpeechJob(ready, opening);
        }

        private Job createSpeechJob(SpeechAudioWindows.Window ready, boolean opening) {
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
            long maxWindowMs = scanSpeech ? BUFFERED_WINDOW_MS + SpeechAudioWindows.MIN_TAIL_MS : BUFFERED_WINDOW_MS;
            var nearby = cache.subMap(positionMs - maxWindowMs - CONTEXT_MS, true, positionMs + CONTEXT_MS, true);
            for (CachedWindow window : nearby.values()) latest = latestStartedCaption(window.captions(), positionMs, latest);
            return latest != null && positionMs < latest.endMs() ? latest.text() : "";
        }

        private long followingWindowMs(long positionMs) {
            long bufferedThroughMs = positionMs;
            for (CachedWindow window = windowAt(bufferedThroughMs); window != null; window = windowAt(bufferedThroughMs)) {
                bufferedThroughMs = window.endMs();
                if (bufferedThroughMs - positionMs >= WINDOW_MS) return BUFFERED_WINDOW_MS;
            }
            return WINDOW_MS;
        }

        private Job createWindow(long startMs, long durationMs, boolean opening) {
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            long windowMs = opening ? FIRST_WINDOW_MS : followingWindowMs(positionMs);
            long endMs = Math.min(durationMs, startMs + windowMs);
            Long nextCachedStart = cache.higherKey(startMs);
            if (nextCachedStart != null) endMs = Math.min(endMs, nextCachedStart);
            return new Job(startMs, endMs, Math.max(0, startMs - CONTEXT_MS), Math.min(durationMs, endMs + CONTEXT_MS), opening, null);
        }

        private AudioClipReader createClipReader() throws IOException {
            int bitrate = audioChannels == 1 || audioChannels == 2 ? 64_000 : C.LENGTH_UNSET;
            MediaSource.Factory factory = hlsTimeline.createMediaSourceFactory(dataSource, () -> ExoMediaSourceFactory.createAudioClipSourceFactory(dataSource, cueIndex));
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
            Provider provider = providerForRequest(window);
            if (!prepareTranscription(window, provider)) return;
            boolean opening = isOpeningWindow(window);
            submit(window, () -> transcribeWindow(window, provider.translator, opening));
        }

        private boolean prepareTranscription(Job window, Provider provider) {
            boolean cloudflare = scanSpeech && provider.translator.service() == Service.CLOUDFLARE;
            if (cloudflare && deferCloudflareUpload(window, provider)) return false;
            assignProvider(window, provider);
            window.firstUploadMs = -1;
            if (cloudflare) window.cloudflareStartedAtMs = SystemClock.elapsedRealtime();
            return true;
        }

        private boolean deferCloudflareUpload(Job window, Provider provider) {
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            long leadMs = provider.cloudflareLeadMs(player.getPlaybackParameters().speed);
            if (window.startMs - positionMs > leadMs) {
                window.task = null;
                return true;
            }
            Log.i(TAG, "provider=CLOUDFLARE action=send_audio mediaStartMs=" + window.startMs + " playheadMs=" + positionMs + " leadMs=" + leadMs);
            return false;
        }

        private Provider providerForRequest(Job window) {
            if (window.provider == null) return window == job ? preferredProvider() : active;
            return window.provider.disabled ? active : window.provider;
        }

        private Provider assignProvider(Job window, Provider provider) {
            if (window.provider != null && window.provider.disabled) window.rateLimitRetried = false;
            if (window.provider != provider) window.cloudflareStartedAtMs = -1;
            window.provider = provider;
            return provider;
        }

        private Provider preferredProvider() {
            for (Provider provider : providers) {
                if (provider == active) break;
                if (provider.available()) return provider;
            }
            return active;
        }

        @Nullable
        private Provider availableProvider(Provider excluded) {
            for (Provider provider : providers) if (provider != excluded && provider.available()) return provider;
            return null;
        }

        private void transcribeWindow(Job window, AudioWindowTranslation provider, boolean opening) {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                List<AudioWindowTranslation.Caption> source = readTranscript(window, provider, opening, startedAt);
                long elapsedMs = SystemClock.elapsedRealtime() - startedAt;
                handler.post(() -> onTranscribed(window, source, elapsedMs));
            } catch (IOException | RuntimeException error) {
                postFailure(window, "transcribe", startedAt, error);
            }
        }

        private List<AudioWindowTranslation.Caption> readTranscript(Job window, AudioWindowTranslation provider, boolean opening, long startedAt) throws IOException {
            Runnable uploaded = () -> {
                long elapsedMs = SystemClock.elapsedRealtime() - startedAt;
                handler.post(() -> onUploadComplete(window, elapsedMs));
            };
            var speech = window.speech;
            if (speech == null) return provider.transcribe(Objects.requireNonNull(window.audio), window.clipStartMs, window.clipEndMs, window.cancellation, opening, uploaded);
            return provider.transcribe(speech, Objects.requireNonNull(speechCacheDir), window.cancellation, opening, uploaded);
        }

        private void onUploadComplete(Job window, long elapsedMs) {
            if (!isPending(window)) return;
            window.firstUploadMs = elapsedMs;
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
            Provider provider = captions.isEmpty() ? Objects.requireNonNull(window.provider) : assignProvider(window, providerForRequest(window));
            boolean opening = isOpeningWindow(window);
            submit(window, () -> translateWindow(window, provider.translator, captions, previous, opening));
        }

        private boolean isOpeningWindow(Job window) {
            return window.opening || scanSpeech && window == job && first;
        }

        private void translateWindow(Job window, AudioWindowTranslation provider, List<AudioWindowTranslation.Caption> captions, WindowContext previous, boolean opening) {
            long startedAt = SystemClock.elapsedRealtime();
            try {
                List<AudioWindowTranslation.Caption> translated = opening
                        ? provider.translateOpening(captions, language, previous.lines(), window.cancellation, caption -> handler.post(() -> onTranslatedCaption(window, caption)))
                        : provider.translate(captions, language, previous.lines(), window.cancellation);
                long elapsedMs = captions.isEmpty() ? 0 : SystemClock.elapsedRealtime() - startedAt;
                handler.post(() -> publish(window, translated, elapsedMs));
            } catch (IOException | RuntimeException error) {
                postFailure(window, "translate", startedAt, error);
            }
        }

        private void onTranslatedCaption(Job window, AudioWindowTranslation.Caption caption) {
            if (!isCurrent(window) || window.provider != active) return;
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
            if (!window.translated.isEmpty()) {
                window.translated.clear();
                scheduleUpdate(0);
            }
            if (window.provider != null && SubtitleTranslationServices.isPermanentFailure(failure.error())) {
                if (!switchProvider(window, failure)) {
                    logFailure(window, failure, false);
                    fail(SubtitleTranslationServices.errorMessage(failure.error()), true);
                }
                return;
            }
            if (window == job && window.provider != null && onProviderFailure(window, failure)) return;
            window.failure = failure;
            if (job == window) scheduleUpdate(0);
        }

        private boolean onProviderFailure(Job window, WindowFailure failure) {
            Provider provider = Objects.requireNonNull(window.provider);
            var limited = failure.error() instanceof SubtitleTranslationProvider.RateLimitedException rateLimit ? rateLimit : null;
            window.providerExhausted = (limited == null || limited.requestAttempted) && provider.failures.recordFailure();
            if (window.providerExhausted) return false;
            if (provider != active && active.available() && !window.hasExpired(subtitlePositionMs(player.getCurrentPosition()))) {
                retryWithProvider(window, active);
                return true;
            }
            if (limited == null) return false;
            long delay = Math.max(POLL_MS, provider.translator.rateLimit.remainingMs());
            if (delay > AudioTranslationRateLimit.SHORT_RETRY_MS || !canRetry(window, delay)) return false;
            scheduleRateLimitRetry(window, failure.stage(), delay);
            return true;
        }

        private boolean canRetry(Job window, long delay) {
            if (window.rateLimitRetried) return false;
            long remaining = retryEndMs(window) - subtitlePositionMs(player.getCurrentPosition());
            return player.isPlaying() ? remaining > (delay + RETRY_SUBTITLE_LEAD_MS) * player.getPlaybackParameters().speed : remaining > 0;
        }

        private long retryEndMs(Job window) {
            Provider provider = Objects.requireNonNull(window.provider);
            if (window.speech == null || !AudioWindowTranslation.requiresSpeechSegments(provider.translator.service())) return window.endMs;
            SpeechAudioAlignment alignment = Objects.requireNonNull(window.speech.alignment());
            return Math.min(window.endMs, alignment.lastSpeechEndMs());
        }

        private void scheduleRateLimitRetry(Job window, String stage, long delay) {
            window.failure = null;
            window.retryAtMs = SystemClock.elapsedRealtime() + delay;
            window.retryTranslate = "translate".equals(stage);
            window.rateLimitRetried = true;
            Log.i(TAG, "provider=" + Objects.requireNonNull(window.provider).translator.service() + " action=retry_window stage=" + stage + " mediaStartMs=" + window.startMs + " waitMs=" + delay);
            scheduleUpdate(0);
        }

        private void skipRateLimitedWindow(Job window, long positionMs) {
            skipWindow(Math.max(window.endMs, positionMs));
            closeWindow();
            Log.i(TAG, "provider=" + Objects.requireNonNull(window.provider).translator.service() + " action=skip_rate_limited_window mediaStartMs=" + window.startMs);
            scheduleUpdate(0);
        }

        private void retryRateLimitedWindow(long positionMs) {
            Job window = job;
            if (window == null || window.retryAtMs < 0 || SystemClock.elapsedRealtime() < window.retryAtMs) return;
            window.retryAtMs = -1;
            if (positionMs >= retryEndMs(window)) skipRateLimitedWindow(window, positionMs);
            else if (window.retryTranslate) restartTranslation(window);
            else transcribe(window);
        }

        private void restartTranslation(Job window) {
            window.context = null;
            translate(window);
        }

        private long markProviderUnavailable(Provider provider, WindowFailure failure) {
            boolean deferred = failure.error() instanceof SubtitleTranslationProvider.RateLimitedException || provider != active && failure.isRecoverable();
            long delay = deferred ? provider.translator.rateLimit.deferRecovery() : 0;
            provider.disabled = !deferred;
            return delay;
        }

        private boolean switchProvider(Job window, WindowFailure failure) {
            Provider previous = Objects.requireNonNull(window.provider);
            long delay = markProviderUnavailable(previous, failure);
            Provider next = previous != active ? active : availableProvider(previous);
            if (next == null) return false;
            active = next;
            if (prepared != null && prepared != window && prepared.provider != null && prepared.provider != next) discardPreparedWindow();
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            boolean expired = window.hasExpired(positionMs);
            Log.i(TAG, "provider=" + previous.translator.service() + " action=switch_provider nextProvider=" + next.translator.service()
                    + " stage=" + failure.stage() + " reason=" + failure.error().getClass().getSimpleName() + " mediaStartMs=" + window.startMs + " recoveryWaitMs=" + delay + " expired=" + expired);
            if (expired) discardExpiredWindow(window, positionMs);
            else retryWithProvider(window, next);
            return true;
        }

        private void discardExpiredWindow(Job window, long positionMs) {
            if (window == job) {
                skipWindow(positionMs);
                closeWindow();
            } else {
                discardPreparedWindow();
            }
            scheduleUpdate(0);
        }

        private void retryWithProvider(Job window, Provider provider) {
            assignProvider(window, provider);
            window.failure = null;
            window.providerExhausted = false;
            window.rateLimitRetried = false;
            if (window.transcript != null) restartTranslation(window);
            else transcribe(window);
        }

        private void fail(int error, boolean tryNext) {
            close();
            failed.accept(tryNext ? providers.get(providers.size() - 1).index : C.INDEX_UNSET, error);
        }

        @Nullable
        private WindowContext previousContext(Job window) {
            if (window == prepared && job != null && job.endMs == window.startMs) return job.context;
            Map.Entry<Long, CachedWindow> previous = cache.lowerEntry(window.startMs);
            return previous != null && previous.getValue().endMs() == window.startMs ? previous.getValue().context() : WindowContext.EMPTY;
        }

        private void publish(Job window, List<AudioWindowTranslation.Caption> captions, long translationMs) {
            if (!isPending(window)) return;
            Provider provider = Objects.requireNonNull(window.provider);
            if (window.cloudflareStartedAtMs >= 0) provider.recordCloudflareProcessing(SystemClock.elapsedRealtime() - window.cloudflareStartedAtMs);
            if (window.firstUploadMs >= 0 || !captions.isEmpty()) provider.failures.reset();
            cacheWindow(window.startMs, new CachedWindow(window.endMs, window.clipEndMs, captions, Objects.requireNonNull(window.context), false));
            long positionMs = Math.max(0, subtitlePositionMs(player.getCurrentPosition()));
            recoverProvider(window, provider, captions, positionMs);
            finishPublishedWindow(window, positionMs);
            Log.i(TAG, "provider=" + provider.translator.service().name() + " mediaStartMs=" + window.startMs + " exportedMs=" + (window.extractedAt - window.startedAt)
                    + " translatedMs=" + (window.transcriptionMs + translationMs) + " playheadMs=" + positionMs
                    + " nextMediaMs=" + nextMs + " cues=" + captions.size() + " transcribedMs=" + window.transcriptionMs
                    + " firstUploadMs=" + window.firstUploadMs + " textTranslatedMs=" + translationMs
                    + " mediaEndMs=" + window.endMs + " audioMs=" + (window.clipEndMs - window.clipStartMs));
            scheduleUpdate(0);
        }

        private void recoverProvider(Job window, Provider provider, List<AudioWindowTranslation.Caption> captions, long positionMs) {
            if (job != window || provider == active || provider.disabled || captions.stream().noneMatch(caption -> caption.endMs() > positionMs)) return;
            active = provider;
            provider.translator.rateLimit.recovered();
            Log.i(TAG, "provider=" + provider.translator.service() + " action=resume mediaStartMs=" + window.startMs);
        }

        private void finishPublishedWindow(Job window, long positionMs) {
            if (job == window) {
                advanceTo(scanSpeech ? window.endMs : Math.max(window.endMs, positionMs));
                closeWindow();
            } else {
                discardPreparedWindow();
            }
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

        private void logFailure(@Nullable Job window, WindowFailure windowFailure, boolean skipWindow) {
            Exception error = windowFailure.error();
            String failure = error instanceof ExportException export ? export.getErrorCodeName() : error.getClass().getSimpleName();
            String http = error instanceof SubtitleTranslationServices.HttpException response ? " http=" + response.status : "";
            Throwable cause = error.getCause();
            StackTraceElement[] origin = cause == null ? error.getStackTrace() : cause.getStackTrace();
            String location = origin.length == 0 ? "" : " origin=" + origin[0];
            Service provider = (window == null || window.provider == null ? active : window.provider).translator.service();
            Log.w(TAG, "provider=" + provider.name() + " mediaStartMs=" + windowFailure.startMs() + " stage=" + windowFailure.stage()
                    + " failure=" + failure + http + " elapsedMs=" + windowFailure.elapsedMs() + " action=" + (skipWindow ? "skip_window" : "end_session") + location);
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

        private boolean reuseSpeechWindow(long positionMs) {
            if (scanFailure != null) return false;
            Job window = job;
            if (!canReuseSpeechJob(window, positionMs)) {
                window = prepared;
                if (!canReuseSpeechJob(window, positionMs) || window.context != null) return reuseScannedWindow(positionMs);
            }
            if (shouldReopenSpeechJob(window, positionMs)) reopenSpeechJob(window, positionMs);
            else retainSpeechJob(window, positionMs);
            return true;
        }

        private boolean canReuseSpeechJob(@Nullable Job window, long positionMs) {
            return contains(window, positionMs) && window.failure == null && window.retryAtMs < 0 && (window.provider == null || !window.provider.disabled);
        }

        private boolean shouldReopenSpeechJob(Job window, long positionMs) {
            Provider provider = window.provider;
            if (window.opening || window.transcript != null || window.cloudflareStartedAtMs < 0 || provider == null || provider.translator.service() != Service.CLOUDFLARE) return false;
            if (!player.getPlayWhenReady() || positionMs - CONTEXT_MS <= window.clipStartMs) return false;
            long elapsedMs = SystemClock.elapsedRealtime() - window.cloudflareStartedAtMs;
            return window.clipEndMs - positionMs < (provider.cloudflareProcessingMs - elapsedMs) * player.getPlaybackParameters().speed;
        }

        private void reopenSpeechJob(Job window, long positionMs) {
            SpeechAudioWindows.Window speech = Objects.requireNonNull(window.speech).fromPosition(positionMs, CONTEXT_MS);
            if (prepared == window || prepared != null && prepared.context != null) discardPreparedWindow();
            closeWindow();
            resumeSpeechWindows(positionMs);
            job = createSpeechJob(speech, true);
            Log.i(TAG, "reopenSpeechWindowMs=" + speech.clipStartMs() + "-" + speech.clipEndMs() + " playheadMs=" + positionMs);
        }

        private void retainSpeechJob(Job window, long positionMs) {
            if (window != job) {
                closeWindow();
                resumeSpeechWindows(window.startMs);
            }
            Log.i(TAG, "reusePendingSpeechWindowMs=" + window.startMs + "-" + window.endMs + " playheadMs=" + positionMs + " uploadedMs=" + window.firstUploadMs);
        }

        private boolean reuseScannedWindow(long positionMs) {
            Map.Entry<Long, SpeechAudioWindows.Window> hit = scanned.floorEntry(positionMs);
            if (hit == null || hit.getValue().endMs() <= positionMs) return false;
            closeWindow();
            discardPreparedWindow();
            resumeSpeechWindows(hit.getKey());
            Log.i(TAG, "reuseSpeechWindowMs=" + nextMs + "-" + hit.getValue().endMs() + " playheadMs=" + positionMs);
            return true;
        }

        private void resumeSpeechWindows(long startMs) {
            nextMs = startMs;
            scanned.headMap(startMs, false).clear();
            first = true;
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

    private record WindowFailure(long startMs, String stage, long elapsedMs, Exception error) {

        private boolean isRecoverable() {
            return ("transcribe".equals(stage) || "translate".equals(stage)) && SubtitleTranslationServices.isRecoverableWindowFailure(error);
        }
    }

    private static final class Provider {

        private final int index;
        private final AudioWindowTranslation translator;
        private final TranslationFailureStreak failures = new TranslationFailureStreak();
        private long cloudflareProcessingMs = INITIAL_CLOUDFLARE_PROCESSING_MS;
        private boolean disabled;

        private Provider(int index, AudioWindowTranslation translator) {
            this.index = index;
            this.translator = translator;
        }

        private boolean available() {
            return !disabled && translator.rateLimit.canRecover();
        }

        private long cloudflareLeadMs(float speed) {
            long wallLeadMs = Math.max(LOOKAHEAD_MS, 2 * cloudflareProcessingMs + CLOUDFLARE_LEAD_RESERVE_MS);
            return (long) Math.min(SPEECH_LOOKAHEAD_MS, wallLeadMs * speed);
        }

        private void recordCloudflareProcessing(long elapsedMs) {
            cloudflareProcessingMs = Math.min(SPEECH_LOOKAHEAD_MS, Math.max(elapsedMs, cloudflareProcessingMs * 7 / 8));
        }
    }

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
        private long firstUploadMs = -1;
        private long cloudflareStartedAtMs = -1;
        private long retryAtMs = -1;
        private boolean rateLimitRetried;
        private boolean retryTranslate;
        private boolean providerExhausted;
        @Nullable private Provider provider;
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

        private boolean canStartTranscription() {
            return (speech != null || audio != null) && task == null && failure == null && retryAtMs < 0;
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
