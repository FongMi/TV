package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;

import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.EpisodeIdentity;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class VodPlaybackState {

    private final Set<SourceId> failedSources;
    private final List<Vod> sources;
    private final List<Flag> flags;
    private VodPlayRequest pendingRequest;
    private VodPlayRequest playingRequest;
    private EpisodeEndTimer episodeEndTimer;
    private MediaMetadata playbackMetadata;
    private PreloadEntry preload;
    private Result quality;
    private History history;
    private VodSourceResume sourceResume;
    private boolean keepSourceHistory;
    private Vod detail;
    private String detailKey;
    private String detailId;
    private boolean sourceDetailRejected;
    private int qualityPosition;
    private boolean autoFallback;
    private boolean useParse;
    private boolean builtin;

    public VodPlaybackState() {
        this.failedSources = new HashSet<>();
        this.sources = new ArrayList<>();
        this.flags = new ArrayList<>();
        this.quality = Result.empty();
        this.detailKey = "";
        this.detailId = "";
    }

    public void reset() {
        failedSources.clear();
        sources.clear();
        flags.clear();
        clearPlayRequest();
        episodeEndTimer = null;
        playbackMetadata = null;
        clearPreload();
        quality = Result.empty();
        history = null;
        sourceResume = null;
        keepSourceHistory = false;
        detail = null;
        detailKey = "";
        detailId = "";
        sourceDetailRejected = false;
        qualityPosition = 0;
        autoFallback = false;
        useParse = false;
        builtin = false;
    }

    void clearFailedSources() {
        if (sourceResume == null || !sourceResume.isSwitchingSources()) failedSources.clear();
    }

    void addFailedSource(String key, String id) {
        if (!id.isEmpty()) failedSources.add(new SourceId(key, id));
    }

    boolean hasFailedSource(Vod item) {
        return failedSources.contains(new SourceId(item.getSiteKey(), item.getId()));
    }

    private record SourceId(String key, String id) {}

    List<Vod> getSources() {
        return sources;
    }

    void setSources(List<Vod> items) {
        sources.clear();
        sources.addAll(items);
    }

    Vod removeFirstSource() {
        return sources.remove(0);
    }

    boolean hasSources() {
        return !sources.isEmpty();
    }

    List<Flag> getFlags() {
        return flags;
    }

    void setFlags(List<Flag> items) {
        flags.clear();
        flags.addAll(items);
    }

    boolean hasFlags() {
        return !flags.isEmpty();
    }

    int getFlagPosition() {
        for (int i = 0; i < flags.size(); i++) if (flags.get(i).isSelected()) return i;
        return 0;
    }

    Flag getFlag() {
        return flags.get(getFlagPosition());
    }

    Episode getEpisode() {
        Flag flag = getFlag();
        int position = flag.getPosition();
        return flag.getEpisodes().get(position >= 0 && position < flag.getEpisodes().size() ? position : 0);
    }

    boolean hasEpisode() {
        return hasFlags() && !getFlag().getEpisodes().isEmpty();
    }

    Episode getRelativeEpisode(int offset) {
        Flag flag = getFlag();
        List<Episode> episodes = flag.getEpisodes();
        int position = Math.clamp(flag.getPosition() + offset, 0, episodes.size() - 1);
        return episodes.get(position);
    }

    @Nullable
    Episode findEpisode(String key, VodPlayRequest request) {
        if (request == null) return null;
        for (Flag flag : flags) {
            Episode episode = findEpisode(key, flag, request);
            if (episode != null) return episode;
        }
        return null;
    }

    @Nullable
    Episode findEpisode(String key, Flag flag, VodPlayRequest request) {
        if (flag == null || request == null) return null;
        for (Episode episode : flag.getEpisodes()) if (request.matches(key, flag, episode)) return episode;
        return null;
    }

    @Nullable
    Flag findFlag(String key, VodPlayRequest request) {
        if (request == null) return null;
        for (Flag flag : flags) if (findEpisode(key, flag, request) != null) return flag;
        return null;
    }

    Result getQuality() {
        return quality;
    }

    void setQuality(Result quality) {
        this.quality = quality;
    }

    int getQualityPosition() {
        return qualityPosition;
    }

    VodPlayRequest createRequest(String key, Flag flag, Episode episode, long startPositionMs) {
        int position = quality.getYouTubeDirectQuality() == null ? qualityPosition : 0;
        return VodPlayRequest.create(key, flag, episode, builtin, position, startPositionMs);
    }

    void applyQuality(VodPlayRequest request, Result result) {
        var url = result.getUrl();
        if (url.getValues().isEmpty()) return;
        if (result.getYouTubeDirectQuality() == null) url.set(request.getQualityPosition());
        else request.applyYouTubeQuality(result);
    }

    void setQualityPosition(int qualityPosition) {
        this.qualityPosition = qualityPosition;
    }

    History getHistory() {
        return history;
    }

    void setHistory(History history) {
        this.history = history;
    }

    @Nullable
    Vod getDetail() {
        return detail;
    }

    void setDetail(@Nullable Vod detail) {
        this.detail = detail;
    }

    String getDetailYear() {
        return detail == null ? "" : detail.getYear();
    }

    boolean isDetailMovie() {
        return detail != null && EpisodeIdentity.isMovieType(detail.getTypeName());
    }

    @Nullable
    VodSourceResume getSourceResume() {
        return sourceResume;
    }

    void setSourceResume(@Nullable VodSourceResume sourceResume) {
        this.sourceResume = sourceResume;
    }

    void keepSourceHistory() {
        keepSourceHistory = true;
    }

    boolean shouldMergeHistory() {
        return !keepSourceHistory;
    }

    boolean isOpeningDetail() {
        return detail == null && !keepSourceHistory && getActiveRequest() == null;
    }

    boolean isDetailRequested(String key, String id) {
        return detailKey.equals(key) && detailId.equals(id);
    }

    void setDetailRequest(String key, String id) {
        detailKey = key == null ? "" : key;
        detailId = id == null ? "" : id;
    }

    boolean isSourceDetailRejected() {
        return sourceDetailRejected;
    }

    void setSourceDetailRejected(boolean rejected) {
        sourceDetailRejected = rejected;
    }

    VodPlayRequest getPendingRequest() {
        return pendingRequest;
    }

    void setPendingRequest(VodPlayRequest pendingRequest) {
        this.pendingRequest = pendingRequest;
        this.qualityPosition = pendingRequest.getQualityPosition();
        this.playingRequest = null;
    }

    VodPlayRequest getPlayingRequest() {
        return playingRequest;
    }

    void setPlayingRequest(VodPlayRequest playingRequest) {
        this.playingRequest = playingRequest;
        this.qualityPosition = quality.getYouTubeDirectQuality() == null ? playingRequest.getQualityPosition() : quality.getUrl().getPosition();
        this.pendingRequest = null;
    }

    @Nullable
    VodPlayRequest getActiveRequest() {
        return pendingRequest != null ? pendingRequest : playingRequest;
    }

    void clearPlayRequest() {
        pendingRequest = null;
        playingRequest = null;
    }

    @Nullable
    EpisodeEndTimer getEpisodeEndTimer() {
        return episodeEndTimer;
    }

    void setEpisodeEndTimer(@Nullable EpisodeEndTimer timer) {
        episodeEndTimer = timer;
    }

    @Nullable
    PreloadEntry getPreload() {
        return preload;
    }

    void beginPreload(VodPlayRequest request) {
        preload = new PreloadEntry(request, null, C.TIME_UNSET);
    }

    void completePreload(Result result, long startPositionMs) {
        if (preload != null) preload = new PreloadEntry(preload.request(), result, startPositionMs);
    }

    @Nullable
    PreloadEntry consumePreload(String key, Flag flag, Episode episode) {
        if (preload == null || preload.isPending() || !preload.request().matches(key, flag, episode)) return null;
        PreloadEntry result = preload;
        clearPreload();
        return result;
    }

    void clearPreload() {
        preload = null;
    }

    @Nullable
    MediaMetadata getPlaybackMetadata() {
        return playbackMetadata;
    }

    void setPlaybackMetadata(MediaMetadata playbackMetadata) {
        this.playbackMetadata = playbackMetadata;
    }

    boolean isAutoFallback() {
        return autoFallback;
    }

    void setAutoFallback(boolean autoFallback) {
        this.autoFallback = autoFallback;
    }

    boolean isUseParse() {
        return useParse;
    }

    boolean isBuiltin() {
        return builtin;
    }

    void setBuiltin(boolean builtin) {
        this.builtin = builtin;
    }

    void setUseParse(boolean useParse) {
        this.useParse = useParse;
    }

    record EpisodeEndTimer(VodPlayRequest request, History history, String uniqueName) {}

    record PreloadEntry(VodPlayRequest request, @Nullable Result result, long startPositionMs) {

        boolean isPending() {
            return result == null;
        }

        boolean hasMediaPreload() {
            return startPositionMs != C.TIME_UNSET;
        }
    }
}
