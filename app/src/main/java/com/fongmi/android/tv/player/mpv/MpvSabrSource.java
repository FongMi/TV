package com.fongmi.android.tv.player.mpv;

import android.net.Uri;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.mpvplayer.MpvTrackSource;
import androidx.media3.mpvplayer.MpvTrackSource.Track;

import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.sabr.SabrLoader;
import com.github.catvod.net.OkHttp;

import java.util.ArrayList;
import java.util.List;

final class MpvSabrSource {

    @Nullable
    static SabrSource getSource(MediaItem item) {
        return item.localConfiguration != null && item.localConfiguration.tag instanceof SabrSource sabr ? sabr : null;
    }

    static MpvTrackSource create(SabrSource sabr) {
        List<Track> tracks = new ArrayList<>();
        for (int i = 0; i < sabr.videos().size(); i++) tracks.add(new Track(Uri.parse(sabr.videoUrl(i)), sabr.videoFormat(i)));
        for (int i = 0; i < sabr.audios().size(); i++) tracks.add(new Track(Uri.parse(sabr.audioUrl(i)), sabr.audioFormat(i)));
        SabrLoader loader = new SabrLoader(sabr, OkHttp.player());
        long durationMs = sabr.durationSeconds() > 0 ? sabr.durationSeconds() * 1000 : C.TIME_UNSET;
        return new MpvTrackSource(tracks, durationMs, loader::createDataSource, loader::cancel);
    }
}
