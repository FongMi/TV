package com.fongmi.android.tv.playback.vod;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.api.DanmakuApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Danmaku;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.player.media.MediaItemFactory;
import com.fongmi.android.tv.setting.DanmakuSetting;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class VodPlaybackMedia {

    private static final String EPISODE_LABEL = "com.fongmi.android.tv.playback.vod.EPISODE_LABEL";

    public static MediaMetadata metadata(History history, @Nullable Flag flag, Episode episode, @Nullable Result result) {
        String title = history.getVodName();
        if (result != null && !result.getList().isEmpty() && !result.getVod().isFolder()) title = result.getVod().getName(title);
        String name = episode.getName();
        if (name.equals(title)) name = "";
        MediaMetadata metadata = MediaItemFactory.buildMetadata(title, name, artwork(history, result));
        if (flag == null || flag.getEpisodes().size() < 2 || name.isEmpty()) return metadata;
        Bundle extras = new Bundle();
        extras.putString(EPISODE_LABEL, name);
        return metadata.buildUpon().setExtras(extras).build();
    }

    public static String episodeLabel(@Nullable MediaMetadata metadata) {
        return metadata == null || metadata.extras == null ? "" : metadata.extras.getString(EPISODE_LABEL, "");
    }

    static String artwork(History history, @Nullable Result result) {
        return result != null && result.hasArtwork() ? result.getArtwork() : history.getVodPic();
    }

    public static void searchDanmaku(Result result, History history, Episode episode, BooleanSupplier isCurrent, Consumer<Danmaku> set, Consumer<Danmaku> add) {
        if (!DanmakuApi.canSearch()) return;
        if (VodConfig.get().getSite(result.getKey()).getDanmaku() == 0) return;
        DanmakuApi.search(history.getVodName(), episode.getName(), danmaku -> {
            if (!isCurrent.getAsBoolean()) return;
            if (DanmakuSetting.isSpiderFirst() && !result.getDanmaku().isEmpty()) add.accept(danmaku);
            else set.accept(danmaku);
        });
    }
}
