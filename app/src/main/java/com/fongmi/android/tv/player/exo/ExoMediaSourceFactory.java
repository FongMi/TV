package com.fongmi.android.tv.player.exo;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.MediaSegment;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.datasource.ProgressiveIsoCache;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.datasource.cache.Cache;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider;
import androidx.media3.exoplayer.libass.LibassPlaybackSession;
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2;
import androidx.media3.exoplayer.source.ContentTypeResolvingMediaSource;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.preload.MediaSourceFactorySupplier;
import androidx.media3.exoplayer.text.SubtitleTranscriptSession;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.extractor.DefaultExtractorsFactory;
import androidx.media3.extractor.mkv.MatroskaExtractor;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.PlaySpec;
import com.fongmi.android.tv.player.media.PlaybackCacheKey;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.UriUtil;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import okhttp3.Call;

public class ExoMediaSourceFactory implements MediaSource.Factory {

    private static final int CACHE_SPACE_PERCENT = 80;

    private static StandaloneDatabaseProvider databaseProvider;
    private static Cache cache;
    private static LeastRecentlyUsedCacheEvictor evictor;
    private static long cacheLimit;

    private final DefaultMediaSourceFactory defaultMediaSourceFactory;
    private final LibassPlaybackSession libassPlaybackSession;
    private final SubtitleTranscriptSession subtitleTranscriptSession;
    @Nullable private final Cache sourceCache;
    @Nullable private final DataSource.Factory upstreamFactory;
    @Nullable private DrmSessionManagerProvider drmProvider;
    private LoadErrorHandlingPolicy loadErrorHandlingPolicy;

    private ExoMediaSourceFactory(LibassPlaybackSession libassPlaybackSession, SubtitleTranscriptSession subtitleTranscriptSession, LoadErrorHandlingPolicy loadErrorHandlingPolicy, @Nullable Cache sourceCache, @Nullable DataSource.Factory upstreamFactory) {
        this.sourceCache = sourceCache;
        this.upstreamFactory = upstreamFactory;
        this.libassPlaybackSession = libassPlaybackSession;
        this.subtitleTranscriptSession = subtitleTranscriptSession;
        this.loadErrorHandlingPolicy = loadErrorHandlingPolicy;
        this.defaultMediaSourceFactory = new DefaultMediaSourceFactory(App.get(), createDefaultExtractorsFactory());
    }

    static MediaSourceFactorySupplier supplier(LibassPlaybackSession libassPlaybackSession, SubtitleTranscriptSession subtitleTranscriptSession, LoadErrorHandlingPolicy loadErrorHandlingPolicy) {
        return new MediaSourceFactorySupplier() {
            @Nullable private Cache cache;
            @Nullable private DataSource.Factory upstream;

            @NonNull
            @Override
            public MediaSourceFactorySupplier setCache(@Nullable Cache cache) {
                this.cache = cache;
                return this;
            }

            @NonNull
            @Override
            public MediaSourceFactorySupplier setDataSourceFactory(@Nullable DataSource.Factory dataSourceFactory) {
                this.upstream = dataSourceFactory;
                return this;
            }

            @Override
            public MediaSource.Factory get() {
                return new ExoMediaSourceFactory(libassPlaybackSession, subtitleTranscriptSession, loadErrorHandlingPolicy, cache, upstream);
            }
        };
    }

    static DataSource.Factory createUpstreamDataSourceFactory(Map<String, String> headers, Auth.Context auth) {
        return createUpstreamDataSourceFactory(headers, OkHttp.player(auth));
    }

    private static DataSource.Factory createUpstreamDataSourceFactory(Map<String, String> headers, Call.Factory calls) {
        HttpDataSource.Factory factory = new OkHttpDataSource.Factory(calls);
        factory.setDefaultRequestProperties(headers == null ? Map.of() : headers);
        return new ResolvingDataSource.Factory(new DefaultDataSource.Factory(App.get(), factory), ExoMediaSourceFactory::resolveProxy);
    }

    private static DataSpec resolveProxy(DataSpec dataSpec) {
        Uri uri = UrlUtil.resolveProxy(dataSpec.uri);
        return uri == dataSpec.uri ? dataSpec : dataSpec.withUri(uri);
    }

    public static DataSource.Factory createDataSourceFactory(Map<String, String> headers) {
        return createDataSourceFactory(headers, null);
    }

    public static DataSource.Factory createDataSourceFactory(Map<String, String> headers, Auth.Context auth) {
        return ProgressiveIsoCache.withReadOnlyCache(createUpstreamDataSourceFactory(headers, auth), getCache(), PlaybackCacheKey.create(headers, auth));
    }

    public static DataSource.Factory createDataSourceFactoryForMediaItem(MediaItem item) {
        return createDataSourceFactory(ExoUtil.extractHeaders(item), ExoUtil.extractAuth(item));
    }

    public static DataSource.Factory createDataSourceFactoryForMediaItem(MediaItem item, UnaryOperator<Call> track) {
        Map<String, String> headers = ExoUtil.extractHeaders(item);
        Auth.Context auth = ExoUtil.extractAuth(item);
        Call.Factory client = OkHttp.player(auth);
        Call.Factory calls = request -> track.apply(client.newCall(request));
        return ProgressiveIsoCache.withReadOnlyCache(createUpstreamDataSourceFactory(headers, calls), getCache(), PlaybackCacheKey.create(headers, auth));
    }

    public static synchronized Cache getCache() {
        if (cache != null) return cache;
        File dir = Path.exoCache();
        cacheLimit = PreloadSetting.getSizeBytes();
        evictor = new LeastRecentlyUsedCacheEvictor(getMaxCacheSize(dir, cacheLimit));
        return cache = new SimpleCache(dir, evictor, getDatabaseProvider());
    }

    static synchronized void updateCacheLimit() {
        long limit = PreloadSetting.getSizeBytes();
        if (cache == null || limit == cacheLimit) return;
        evictor.setMaxBytes(getMaxCacheSize(Path.exoCache(), limit));
        cacheLimit = limit;
    }

    private static StandaloneDatabaseProvider getDatabaseProvider() {
        if (databaseProvider == null) databaseProvider = new StandaloneDatabaseProvider(App.get());
        return databaseProvider;
    }

    private static long getMaxCacheSize(File dir, long maxCacheBytes) {
        long availableBytes = Math.max(0, Path.available(dir));
        if (availableBytes >= maxCacheBytes * 100 / CACHE_SPACE_PERCENT) return maxCacheBytes;
        long usedBytes = Path.size(dir);
        long storageBudget = (usedBytes + availableBytes) * CACHE_SPACE_PERCENT / 100;
        return Math.min(maxCacheBytes, storageBudget);
    }

    @NonNull
    @Override
    public MediaSource.Factory setDrmSessionManagerProvider(@NonNull DrmSessionManagerProvider drmSessionManagerProvider) {
        this.drmProvider = drmSessionManagerProvider;
        return this;
    }

    @NonNull
    @Override
    public MediaSource.Factory setLoadErrorHandlingPolicy(@NonNull LoadErrorHandlingPolicy loadErrorHandlingPolicy) {
        this.loadErrorHandlingPolicy = loadErrorHandlingPolicy;
        return this;
    }

    @NonNull
    @Override
    public @C.ContentType int[] getSupportedTypes() {
        return defaultMediaSourceFactory.getSupportedTypes();
    }

    @NonNull
    @Override
    public MediaSource createMediaSource(@NonNull MediaItem mediaItem) {
        List<MediaSegment> segments = ConcatenatingUrl.parse(mediaItem.localConfiguration.uri.toString(), UriUtil::uri);
        DataSource.Factory dataSourceFactory = createPlaybackDataSource(mediaItem, segments.isEmpty());
        return libassPlaybackSession.createMediaSource(mediaItem, dataSourceFactory, createDefaultExtractorsFactory(), subtitleTranscriptSession,
                factory -> createConfiguredSource(factory, dataSourceFactory, mediaItem, segments));
    }

    private DataSource.Factory createPlaybackDataSource(MediaItem mediaItem, boolean reuseManifest) {
        Map<String, String> headers = ExoUtil.extractHeaders(mediaItem);
        Auth.Context auth = ExoUtil.extractAuth(mediaItem);
        DataSource.Factory upstream = upstreamFactory == null ? createUpstreamDataSourceFactory(headers, auth) : upstreamFactory;
        if (mediaItem.localConfiguration.tag instanceof SabrSource sabr) return SabrDataSource.wrap(upstream, sabr);
        DataSource.Factory cached = ProgressiveIsoCache.withReadOnlyCache(upstream, sourceCache == null ? getCache() : sourceCache, PlaybackCacheKey.create(headers, auth));
        return reuseManifest ? ContentTypeResolvingMediaSource.withManifestReuse(cached) : cached;
    }

    private MediaSource createConfiguredSource(DefaultMediaSourceFactory factory, DataSource.Factory dataSourceFactory, MediaItem mediaItem, List<MediaSegment> segments) {
        boolean live = Integer.valueOf(MediaMetadata.MEDIA_TYPE_TV_CHANNEL).equals(mediaItem.mediaMetadata.mediaType);
        LoadErrorHandlingPolicy policy = mediaItem.localConfiguration.tag instanceof SabrSource ? SabrDataSource.LOAD_POLICY : loadErrorHandlingPolicy;
        factory.setLoadErrorHandlingPolicy(policy).setProgressiveLiveEnabled(live);
        if (drmProvider != null) factory.setDrmSessionManagerProvider(drmProvider);
        MediaSource.Factory resolving = new ContentTypeResolvingMediaSource.Factory(factory, dataSourceFactory).setManifestMimeTypeHintProvider(PlaySpec::getManifestHint);
        return segments.isEmpty() ? resolving.createMediaSource(mediaItem) : ConcatenatingMediaSource2.createFromSegments(mediaItem, resolving, segments);
    }

    private static DefaultExtractorsFactory createDefaultExtractorsFactory() {
        return new DefaultExtractorsFactory().setMatroskaExtractorFlagsForHttpSources(MatroskaExtractor.FLAG_DEFER_SEEK_FOR_CUES);
    }
}
