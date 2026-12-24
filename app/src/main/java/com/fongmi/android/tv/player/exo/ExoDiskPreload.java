package com.fongmi.android.tv.player.exo;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PriorityTaskManager;
import androidx.media3.common.util.PlaybackRequestHeaders;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.preload.DiskPreloadManager;

import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.player.media.PlaybackCacheKey;
import com.fongmi.android.tv.setting.PreloadSetting;
import com.github.catvod.utils.Auth;

import java.util.Map;

final class ExoDiskPreload {

    private final PriorityTaskManager priorityTaskManager;
    private DiskPreloadManager manager;
    private Map<String, String> headers;
    private Auth.Context auth;

    ExoDiskPreload(PriorityTaskManager priorityTaskManager) {
        this.priorityTaskManager = priorityTaskManager;
    }

    void start(ExoPlayer player, MediaItem mediaItem) {
        boolean proxy = MediaItemFactory.isProxy(mediaItem);
        boolean usePlaybackManifest = proxy || MediaItemFactory.getM3uTag(mediaItem) != null;
        if (!PreloadSetting.isEnabled() || !DiskPreloadManager.canStart(mediaItem, usePlaybackManifest) || MediaItemFactory.hasCustomProxyConfiguration(mediaItem) || MediaItemFactory.getCmgConfiguration(mediaItem.localConfiguration.uri) != null) {
            release();
            return;
        }
        ExoMediaSourceFactory.updateCacheLimit();
        Map<String, String> headers = PlaybackRequestHeaders.from(mediaItem);
        Auth.Context auth = ExoUtil.extractAuth(mediaItem);
        if (manager == null || !headers.equals(this.headers) || auth != this.auth) {
            release();
            manager = createManager(headers, auth);
            this.headers = headers;
            this.auth = auth;
        }
        DiskPreloadManager.Options options = createOptions();
        if (usePlaybackManifest) manager.startFromPlaybackManifest(player, mediaItem, options);
        else manager.start(player, mediaItem, options);
    }

    void stop() {
        if (manager != null) manager.stop();
    }

    void release() {
        if (manager == null) return;
        manager.release();
        manager = null;
        headers = null;
        auth = null;
    }

    private DiskPreloadManager createManager(Map<String, String> headers, Auth.Context auth) {
        return new DiskPreloadManager.Builder(ExoMediaSourceFactory.getCache(), ExoMediaSourceFactory.createUpstreamDataSourceFactory(headers, auth), ExoUtil.buildRenderersFactory())
                .setCacheKeyFactory(PlaybackCacheKey.create(headers, auth)).setPriorityTaskManager(priorityTaskManager).build();
    }

    private DiskPreloadManager.Options createOptions() {
        return DiskPreloadManager.Options.builder().setDurationMs(PreloadSetting.getDurationMs()).setMaxThreads(PreloadSetting.getThreads()).build();
    }
}
