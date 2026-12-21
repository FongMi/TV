package com.fongmi.android.tv.player.exo;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.ResolvingDataSource;
import androidx.media3.datasource.okhttp.OkHttpDataSource;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager;
import androidx.media3.exoplayer.drm.DefaultDrmSessionManagerProvider;
import androidx.media3.exoplayer.drm.DrmSessionManager;
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider;
import androidx.media3.exoplayer.drm.FrameworkMediaDrm;
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback;
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.media.ConcatenatingUrl;
import com.fongmi.android.tv.player.media.MediaSegment;
import com.fongmi.android.tv.player.media.LocalClearKeyLicense;
import com.fongmi.android.tv.player.sabr.SabrDataSource;
import com.fongmi.android.tv.player.sabr.SabrLoader;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Auth;
import com.github.catvod.utils.UriUtil;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

final class ExoMediaSourceFactory implements MediaSource.Factory {

    private final DefaultMediaSourceFactory defaults = new DefaultMediaSourceFactory(App.get());
    private DrmSessionManagerProvider drmProvider = new DefaultDrmSessionManagerProvider();
    private LoadErrorHandlingPolicy loadErrorHandlingPolicy = new DefaultLoadErrorHandlingPolicy();

    private DataSource.Factory createDataSource(MediaItem item) {
        Map<String, String> headers = ExoUtil.extractHeaders(item);
        Auth.Context auth = ExoUtil.extractAuth(item);
        var http = new OkHttpDataSource.Factory(OkHttp.player(auth)).setDefaultRequestProperties(headers);
        var upstream = new ResolvingDataSource.Factory(new DefaultDataSource.Factory(App.get(), http), ExoMediaSourceFactory::resolveProxy);
        if (auth != null && auth.isSmb()) return withSmbAuth(upstream, headers, auth);
        if (item.localConfiguration.tag instanceof SabrSource sabr) return SabrDataSource.wrap(upstream, new SabrLoader(sabr, OkHttp.player(auth)));
        return upstream;
    }

    private static DataSource.Factory withSmbAuth(DataSource.Factory upstream, Map<String, String> headers, Auth.Context auth) {
        return new ResolvingDataSource.Factory(upstream, new ResolvingDataSource.Resolver() {
            @Override
            public DataSpec resolveDataSpec(DataSpec spec) {
                String url = spec.uri.toString();
                String resolved = auth.getUrl(url, headers);
                return url.equals(resolved) ? spec : spec.withUri(Uri.parse(resolved));
            }

            @Override
            public Uri resolveReportedUri(Uri uri) {
                return Auth.stripSmbUserInfo(uri);
            }
        });
    }

    private static DataSpec resolveProxy(DataSpec spec) {
        Uri uri = UrlUtil.resolveProxy(spec.uri);
        return uri.equals(spec.uri) ? spec : spec.withUri(uri);
    }

    @NonNull
    @Override
    public MediaSource.Factory setDrmSessionManagerProvider(@NonNull DrmSessionManagerProvider provider) {
        drmProvider = provider;
        return this;
    }

    @NonNull
    @Override
    public MediaSource.Factory setLoadErrorHandlingPolicy(@NonNull LoadErrorHandlingPolicy policy) {
        loadErrorHandlingPolicy = policy;
        return this;
    }

    @NonNull
    @Override
    public @C.ContentType int[] getSupportedTypes() {
        return defaults.getSupportedTypes();
    }

    private DrmSessionManager createDrmSessionManager(MediaItem item) {
        MediaItem.DrmConfiguration drm = item.localConfiguration.drmConfiguration;
        if (LocalClearKeyLicense.parse(drm).isEmpty()) return drmProvider.get(item);
        LocalMediaDrmCallback callback = new LocalMediaDrmCallback(drm.licenseUri.toString().getBytes(StandardCharsets.UTF_8));
        return new DefaultDrmSessionManager.Builder().setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER).build(callback);
    }

    @NonNull
    @Override
    public MediaSource createMediaSource(@NonNull MediaItem item) {
        List<MediaSegment> segments = ConcatenatingUrl.parse(item.localConfiguration.uri.toString(), UriUtil::uri);
        boolean sabr = item.localConfiguration.tag instanceof SabrSource;
        DefaultMediaSourceFactory factory = new DefaultMediaSourceFactory(createDataSource(item));
        factory.setLoadErrorHandlingPolicy(sabr ? SabrDataSource.LOAD_POLICY : loadErrorHandlingPolicy);
        factory.setDrmSessionManagerProvider(this::createDrmSessionManager);
        if (segments.isEmpty()) return factory.createMediaSource(item);
        ConcatenatingMediaSource2.Builder builder = new ConcatenatingMediaSource2.Builder().setMediaItem(item);
        for (MediaSegment segment : segments) {
            MediaItem child = item.buildUpon().setUri(segment.uri).build();
            builder.add(factory.createMediaSource(child), segment.durationMs);
        }
        return builder.build();
    }
}
