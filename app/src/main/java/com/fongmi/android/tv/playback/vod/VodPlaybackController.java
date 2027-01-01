package com.fongmi.android.tv.playback.vod;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackRegionObserver;
import androidx.media3.common.PlaybackRegionObserver.Region;
import androidx.media3.common.Player;
import androidx.media3.common.util.Clock;

import com.fongmi.android.tv.KeepUpdater;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.EpisodeIdentity;
import com.fongmi.android.tv.bean.EpisodeIdentity.Match;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Keep;
import com.fongmi.android.tv.bean.Parse;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.SkipSegment;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.playback.PlaybackResult;
import com.fongmi.android.tv.playback.vod.VodHistoryPolicy.Selection;
import com.fongmi.android.tv.player.PlayerManager;
import com.fongmi.android.tv.player.extractor.SabrSource;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SourceUrl;
import com.fongmi.android.tv.utils.Util;
import com.github.catvod.utils.RuntimeModule;
import com.github.catvod.utils.Trans;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;

public class VodPlaybackController {

    private static final String PUSH_PREFIX = "push://";
    private static final String SEARCH_PREFIX = "msearch:";

    private final VodPlaybackHost host;
    private final VodDataSource dataSource;
    private final VodPlaybackState state;
    private final VodHistoryPolicy historyPolicy;
    private final VodFallbackPolicy fallbackPolicy;
    private final VodPreloader preloader;
    private final VerificationRetryPolicy verificationRetry = new VerificationRetryPolicy();
    private History lastHistory;
    private SkipSegment activeSkip;
    private boolean manualEndingTriggered;
    private PlaybackRegionObserver<SkipSegment> nativeSkipObserver;
    private VodSkipEditor skipEditor;

    public VodPlaybackController(VodPlaybackHost host, VodDataSource dataSource, VodPlaybackState state) {
        this.host = host;
        this.dataSource = dataSource;
        this.state = state;
        this.historyPolicy = new VodHistoryPolicy();
        this.fallbackPolicy = new VodFallbackPolicy(this, state, host, dataSource);
        this.preloader = new VodPreloader(host, dataSource, state);
    }

    public void reset() {
        host.onDetailFallbackCancelled();
        clearEpisodeEndTimer();
        verificationRetry.reset();
        fallbackPolicy.cancelSearch();
        dataSource.cancelContent();
        preloader.clear();
        state.reset();
        host.renderSources(state.getSources());
        clearSkipState();
    }

    private void clearSkipState() {
        activeSkip = null;
        manualEndingTriggered = false;
        releaseNativeSkip();
    }

    public void releaseNativeSkip() {
        if (nativeSkipObserver != null) nativeSkipObserver.close();
        nativeSkipObserver = null;
    }

    public void checkId() {
        String id = resolveVodId();
        if (id.isEmpty() || id.startsWith(SEARCH_PREFIX)) detailUnavailable(null);
        else if (!state.isDetailRequested(host.getVodKey(), id)) requestDetail();
    }

    private String resolveVodId() {
        String id = host.getVodId();
        if (!Source.isPush(id)) return id;
        host.usePushId(id);
        return host.getVodId();
    }

    public void createKeep(History history) {
        Keep keep = new Keep();
        keep.setKey(host.getHistoryKey());
        keep.setCid(VodConfig.getCid());
        keep.setSiteName(VodConfig.get().getSite(host.getVodKey()).getName());
        keep.setCreateTime(System.currentTimeMillis());
        saveKeep(keep, history);
    }

    public void updateKeep(History history) {
        Keep keep = Keep.find(host.getHistoryKey());
        if (keep != null) saveKeep(keep, history);
    }

    private void saveKeep(Keep keep, History history) {
        keep.setVodName(history.getVodName());
        keep.setVodPic(history.getVodPic());
        keep.save();
        KeepUpdater.viewed(keep, state.getDetail());
    }

    public void requestDetail() {
        state.setSourceDetailRejected(false);
        String key = host.getVodKey();
        String id = host.getVodId();
        bindDetailRequest(key, id);
        dataSource.detailContent(key, id, state.isBuiltin());
    }

    private void bindDetailRequest(String key, String id) {
        state.setDetailRequest(key, id);
        state.setBuiltin(SiteApi.PUSH.equals(key) && Source.isBuiltin(id));
    }

    public void onDetailResult(VodDetailResult detail) {
        if (detail == null || state.isSourceDetailRejected() || host.isHostFinishing() || !detail.matches(host.getVodKey(), host.getVodId())) return;
        Result result = detail.result();
        Vod item = result.getVod();
        Flag first = item.isFolder() ? null : Flag.firstWithEpisodes(prepareFlags(item));
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.isSwitchingSources() && state.getActiveRequest() == null) {
            if (first == null) rejectSourceEpisode();
            else loadSourceDetail(resume, result, first);
            return;
        }
        if (first == null) detailUnavailable(result);
        else detailLoaded(item, first);
        host.showDetailMessage(result.getMsg());
    }

    private List<Flag> prepareFlags(Vod item) {
        List<Flag> flags = item.getFlags();
        for (Flag flag : flags) flag.getEpisodes().removeIf(episode -> episode.getUrl().trim().isEmpty());
        return flags;
    }

    private void updateVod(Vod item) {
        History history = state.getHistory();
        if (history == null || item.isFolder()) return;
        replaceVodId(history, item.getId());
        mergeFlags(prepareFlags(item), history.isRevSort());
        if (!item.getName().isEmpty()) item.checkName(history.getVodName());
        Vod detail = state.getDetail();
        if (detail != null) detail.updateDetail(item);
        updateHistory(history, item);
        host.renderVodUpdate(detail == null ? item : detail);
        publishActivePlaybackMetadata();
    }

    private void updateHistory(History history, Vod item) {
        String pic = item.getPic();
        String name = item.getName();
        boolean hasPic = !pic.isEmpty();
        boolean hasName = !name.isEmpty();
        if (hasPic) history.setVodPic(pic);
        if (hasName) history.setVodName(name);
        if (hasName || hasPic) historyPolicy.saveCurrent(history);
    }

    private void publishActivePlaybackMetadata() {
        Episode episode = findEpisode(state.getActiveRequest());
        if (episode != null) publishPlaybackMetadata(episode);
    }

    private void replaceVodId(History history, String id) {
        if (id.isEmpty()) return;
        if (Source.isPush(host.getVodId()) && !Source.isPush(id)) id = PUSH_PREFIX + id;
        if (id.equals(host.getVodId())) return;
        String oldKey = host.getHistoryKey();
        preloader.clear();
        host.setVodId(id);
        state.setDetailRequest(host.getVodKey(), id);
        Vod detail = state.getDetail();
        if (detail != null) detail.setId(id);
        String newKey = host.getHistoryKey();
        history.replace(newKey);
        Keep.replace(oldKey, newKey);
    }

    public void onPlaybackResult(PlaybackResult<VodPlayRequest> playback) {
        if (playback == null || cannotApply(playback)) return;
        restoreSource();
        applyPlaybackResult(playback.result(), playback.request());
    }

    public boolean isCurrentResult(Result result) {
        return !host.isHostFinishing() && state.getPendingRequest() == null && state.getQuality() == result;
    }

    private boolean redirectPush(Result result) {
        if (result.hasMsg() || !Source.isPush(result.getUrl().v())) return false;
        redirectPush(result.getUrl().v());
        return true;
    }

    public void redirectPush(String url) {
        String target = url.substring(PUSH_PREFIX.length());
        fallbackPolicy.cancelSearch();
        state.setSourceResume(null);
        clearEpisodeEndTimer();
        dataSource.cancelContent();
        preloader.clear();
        state.clearPlayRequest();
        String id = host.getVodId();
        boolean sameVideo = SiteApi.PUSH.equals(host.getVodKey()) && Source.isPush(id) && id.substring(PUSH_PREFIX.length()).equals(target);
        if (target.isEmpty() || sameVideo) playbackError(ResUtil.getString(R.string.error_play_url));
        else host.openPush(target);
    }

    private void applyPlaybackResult(Result result, VodPlayRequest request) {
        Episode episode = findEpisode(request);
        if (episode == null) return;
        state.applyQuality(request, result);
        if (redirectPush(result)) return;
        if (!result.getResolvedEpisodes().isEmpty()) {
            VodSourceResume resume = state.getSourceResume();
            if (resume == null || !resume.matches(request)) resolveEpisodes(result, request);
            else if (resume.isSwitchingSources()) rejectSourceEpisode();
            else chooseResolvedSourceEpisode(result, request, resume);
            return;
        }
        long position = requestedStartPositionMs(result, request);
        applyPlaybackState(result, request, position);
        renderPlaybackResult(result, episode);
        startPlayback(result, position == C.TIME_UNSET ? startPositionMs() : position, episode);
        preloader.update(result);
    }

    private void chooseResolvedSourceEpisode(Result result, VodPlayRequest request, VodSourceResume resume) {
        updateResolvedVod(result);
        Flag flag = state.findFlag(host.getVodKey(), request);
        updateResolvedEpisodes(flag, request.getId(), result.getResolvedEpisodes());
        state.clearPlayRequest();
        chooseSourceEpisode(resume, flag);
    }

    private void resolveEpisodes(Result result, VodPlayRequest request) {
        updateResolvedVod(result);
        Flag flag = state.findFlag(host.getVodKey(), request);
        Episode selected = updateResolvedEpisodes(flag, request.getId(), result.getResolvedEpisodes());
        selectResolvedEpisode(flag, selected);
        requestResolvedPlayback(flag, selected, result, request);
    }

    private void updateResolvedVod(Result result) {
        if (result.getList().isEmpty()) return;
        updateVod(result.getVod());
        result.setList(List.of());
    }

    private Episode updateResolvedEpisodes(Flag flag, String id, List<Episode> items) {
        List<Episode> episodes = new ArrayList<>(items);
        Episode selected = episodes.stream().filter(Episode::isSelected).findFirst().orElseThrow();
        if (state.getHistory().isRevSort()) Collections.reverse(episodes);
        replaceResolvedEpisodes(flag, SourceUrl.original(id), episodes);
        return selected;
    }

    private void requestResolvedPlayback(Flag flag, Episode episode, Result result, VodPlayRequest request) {
        VodPlayRequest next = request.withEpisode(episode);
        updateEpisodeEndTimer(flag, episode, next);
        state.setPendingRequest(next);
        host.renderEpisodes(flag.getEpisodes());
        host.renderEpisodeSelection(episode);
        dataSource.resolveContent(next, result);
        host.onPlaybackRequested();
    }

    private void selectResolvedEpisode(Flag flag, Episode episode) {
        flag.toggle(true, episode);
        preloader.clear();
        History history = state.getHistory();
        long position = history.getPosition();
        long duration = history.getDuration();
        historyPolicy.updateEpisode(history, flag, episode);
        history.setPosition(position);
        history.setDuration(duration);
    }

    private void replaceResolvedEpisodes(Flag flag, String id, List<Episode> episodes) {
        List<Episode> current = flag.getEpisodes();
        int position = -1;
        for (int i = current.size() - 1; i >= 0; i--) {
            if (!SourceUrl.original(current.get(i).getUrl()).equals(id)) continue;
            position = i;
            current.remove(i);
        }
        if (position < 0) throw new IllegalStateException("Source episode is no longer selected");
        current.addAll(position, episodes);
    }

    private void renderPlaybackResult(Result result, Episode episode) {
        renderPlaybackInfo(result);
        host.loadDanmaku(result, state.getHistory(), episode);
    }

    private void renderPlaybackInfo(Result result) {
        host.renderUseParse(state.isUseParse());
        host.renderQuality(result, hasQualityRow(result));
        if (result.hasDesc()) host.renderDescription(result.getDesc());
        host.renderArtwork(VodPlaybackMedia.artwork(state.getHistory(), result));
    }

    private long requestedStartPositionMs(Result result, VodPlayRequest request) {
        if (request.isReplay()) return Math.max(0, VodSkipPolicy.openingPositionMs(state.getHistory(), result));
        return request.getStartPositionMs();
    }

    private void applyPlaybackState(Result result, VodPlayRequest request, long startPositionMs) {
        clearSkipState();
        state.setQuality(result);
        state.setPlayingRequest(request);
        state.setUseParse(result.isUseParse());
        if (startPositionMs != C.TIME_UNSET) state.getHistory().setPosition(startPositionMs);
        else if (result.hasPosition()) state.getHistory().setPosition(result.getPosition());
        if (!result.getList().isEmpty()) updateVod(result.getVod());
    }

    private void startPlayback(Result result, long startPositionMs, Episode episode) {
        MediaMetadata metadata = publishPlaybackMetadata(episode);
        host.startPlayback(result, state.isUseParse(), startPositionMs, metadata);
    }

    public void selectFlag(Flag item) {
        if (!state.hasFlags()) return;
        Flag selected = resolveFlag(item);
        if (selected.isBlockedByMissingNewPipe()) {
            host.showDetailMessage(Notify.getMissingModuleMessage(RuntimeModule.NEWPIPE));
            return;
        }
        if (selected.isSelected() || selected.getEpisodes().isEmpty()) return;
        fallbackPolicy.cancelMatchingSources();
        if (continueSourceOnLine(selected)) return;
        activateFlag(selected);
        if (!isChoosingSourceEpisode()) seamless(selected);
    }

    private void activateFlag(Flag selected) {
        preloader.clear();
        bindFlag(selected);
    }

    private void bindFlag(Flag selected) {
        for (Flag flag : state.getFlags()) flag.setSelected(selected);
        host.renderFlagSelection(selected);
        host.renderEpisodes(selected.getEpisodes());
        host.renderQualityVisible(false);
    }

    public void selectEpisode(Episode item) {
        VodPlaybackState.EpisodeEndTimer timer = state.getEpisodeEndTimer();
        if (timer != null && state.hasFlags() && !timer.request().matches(host.getVodKey(), state.getFlag(), item)) clearEpisodeEndTimer();
        VodSourceResume resume = state.getSourceResume();
        boolean replacingManualEpisode = resume != null && resume.isManualSource() && resume.matches(state.getActiveRequest());
        if (state.hasFlags() && resume != null && (resume.isChoosingEpisode() || replacingManualEpisode)) {
            Flag flag = state.getFlag();
            if (item.getUrl().isEmpty() || !flag.getEpisodes().contains(item)) return;
            fallbackPolicy.cancelMatchingSources();
            if (replacingManualEpisode) prepareLineResume(resume);
            playSourceEpisode(flag, item, resume);
            return;
        }
        if (resume == null && state.getActiveRequest() == null && resumeSelectedHistory(item)) return;
        selectEpisodeForPlayback(item);
    }

    private boolean resumeSelectedHistory(Episode episode) {
        History history = state.getHistory();
        if (history == null || history.getPosition() <= 0 || !state.hasFlags() || !host.getVodPlayId().isEmpty() || !host.getVodMark().isEmpty()) return false;
        Flag flag = state.getFlag();
        List<Flag> selected = VodSourceResume.selectedEpisode(flag, episode);
        if (EpisodeIdentity.findSaved(selected, history) == null) return false;
        History.Resume saved = history.findSavedResume(selected);
        if (saved == null) {
            history.selectEpisode(flag, episode);
            return false;
        }
        resumeFromHistory(new History.Resume(flag, episode, saved.progress()));
        return true;
    }

    private void selectEpisodeForPlayback(Episode item) {
        if (!state.hasFlags()) return;
        cancelSourceResume();
        if (!host.getVodPlayId().isEmpty()) host.clearVodPlayId();
        if (preloader.seek(item)) return;
        saveCurrentHistory();
        Flag selected = state.getFlag();
        for (Flag flag : state.getFlags()) flag.toggle(flag == selected, item);
        historyPolicy.updateEpisode(state.getHistory(), selected, item);
        host.renderEpisodeSelection(item);
        playEpisode(item);
    }

    public void onPreloadError(VodPlayRequest request) {
        preloader.onError(request);
    }

    public void onPreloadTransition(VodPlayRequest request, long oldPositionMs, long oldDurationMs) {
        VodPlaybackState.PreloadEntry preload = state.getPreload();
        if (preload == null || preload.isPending() || preload.request() != request) return;
        Flag selected = state.findFlag(host.getVodKey(), request);
        Episode episode = state.findEpisode(host.getVodKey(), selected, request);
        if (episode == null) return;
        cancelSourceResume();
        saveHistory(false, System.currentTimeMillis(), oldPositionMs, oldDurationMs);
        state.consumePreload(host.getVodKey(), selected, episode);
        for (Flag flag : state.getFlags()) flag.toggle(flag == selected, episode);
        historyPolicy.updateEpisode(state.getHistory(), selected, episode);
        host.renderEpisodeSelection(episode);
        applyPlaybackState(preload.result(), request, requestedStartPositionMs(preload.result(), request));
        renderPlaybackResult(preload.result(), episode);
        publishPlaybackMetadata(episode);
        preloader.update(preload.result());
        bindNativeSkip();
    }

    private void playEpisode(Episode item) {
        VodPlaybackState.PreloadEntry preload = preloader.consume(item);
        host.stopPlaybackForEpisodeTransition();
        if (preload == null) {
            requestSelectedEpisode();
            return;
        }
        applyPlaybackResult(preload.result(), preload.request());
    }

    public void selectQuality(Result result) {
        selectQuality(result, null);
    }

    private void selectQuality(Result result, @Nullable VodPlayRequest.YouTubeQuality youTubeQuality) {
        if (!state.hasEpisode() || !state.getEpisode().isSelected() || isChoosingSourceEpisode()) return;
        if (redirectPush(result)) return;
        long position = host.getPlayerPosition();
        saveCurrentHistory();
        if (result.getYouTubeDirectQuality() == null) state.setQualityPosition(result.getUrl().getPosition());
        preloader.clear();
        host.stopPlaybackForRefresh();
        requestPlayer(state.getFlag(), state.getEpisode(), position, youTubeQuality);
    }

    @Nullable
    public Result getYouTubeVideoQualities() {
        Result result = state.getQuality();
        return state.hasEpisode() && state.getPlayingRequest() != null && isCurrentResult(result) && result.getYouTubeDirectQuality() != null && result.getUrl().isMulti() ? result : null;
    }

    public boolean selectYouTubeVideoQuality(Result result, int position) {
        if (result == null || getYouTubeVideoQualities() != result || position < 0 || position >= result.getUrl().getValues().size()) return false;
        String videoId = result.getYouTubeQualityVideoId();
        if (videoId == null) return false;
        if (position != result.getUrl().getPosition()) selectQuality(result, new VodPlayRequest.YouTubeQuality(videoId, position));
        return true;
    }

    private boolean hasQualityRow(Result result) {
        return result.getYouTubeDirectQuality() == null && result.getUrl().isMulti();
    }

    public void selectParse(Parse item) {
        VodConfig.get().setParse(item);
        refresh();
    }

    private void mergeFlags(List<Flag> items, boolean reverse) {
        if (items.isEmpty()) return;
        if (state.hasFlags()) {
            Flag activated = state.getFlag();
            for (Flag item : items) mergeFlag(activated, item, reverse);
        } else {
            state.setFlags(items);
        }
        host.renderFlags(state.getFlags());
    }

    public void selectSource(Vod item) {
        switchSource(item, false);
    }

    void fallbackSource(Vod item) {
        switchSource(item, true);
    }

    private void switchSource(Vod item, boolean autoFallback) {
        if (item.isFolder() || host.isHostFinishing() || fallbackPolicy.isCurrentSource(item)) return;
        if (!autoFallback) fallbackPolicy.cancelSearch();
        state.setAutoFallback(autoFallback);
        saveCurrentHistory();
        prepareSourceResume(item, autoFallback);
        clearSourcePlayback();
        host.prepareSource(item);
        requestDetail();
    }

    private void prepareSourceResume(Vod item, boolean autoFallback) {
        VodSourceResume resume = state.getSourceResume();
        if (resume == null) resume = captureSourceResume(false);
        if (resume != null) {
            if (!autoFallback) resume.clearUnmatchedSource();
            resume.switchSource(item, host.getVodKey(), host.getVodId());
            host.clearVodMark();
        } else {
            clearEpisodeEndTimer();
        }
        state.setSourceResume(resume);
    }

    private void clearSourcePlayback() {
        preloader.clear();
        dataSource.cancelPlaybackContent();
        state.clearPlayRequest();
        state.setQuality(Result.empty());
        state.setQualityPosition(0);
        clearSkipState();
        state.setHistory(null);
        state.setDetail(null);
        clearFlags();
    }

    private void clearFlags() {
        state.setFlags(List.of());
        host.renderFlags(state.getFlags());
        host.renderEpisodes(List.of());
    }

    private void loadSourceDetail(VodSourceResume resume, Result result, Flag first) {
        Vod item = result.getVod();
        Match match = resume.match(item.getName(), item.getYear(), item.getFlags(), host.getVodPlayId(), EpisodeIdentity.isMovieType(item.getTypeName()));
        if (match == null) {
            resume.rememberUnmatchedSource(item, first);
            rejectSourceEpisode();
            return;
        }
        History history = applyDetail(item).history();
        host.clearVodPlayId();
        playSourceEpisode(match.flag(), match.episode(), resume);
        if (history.isRevSort()) reverseEpisode(true);
        host.showDetailMessage(result.getMsg());
    }

    private void rejectSourceEpisode() {
        boolean wasPlaying = state.getPlayingRequest() != null;
        state.setSourceDetailRejected(true);
        state.addFailedSource(host.getVodKey(), host.getVodId());
        state.clearPlayRequest();
        if (state.hasFlags()) clearFlags();
        preloader.clear();
        dataSource.cancelPlaybackContent();
        if (wasPlaying) host.stopPlaybackForRefresh();
        fallbackPolicy.tryNextMatchingSource();
    }

    void sourceSwitchFailed() {
        String message = ResUtil.getString(R.string.play_source_failed);
        fallbackPolicy.cancelSearch();
        host.onDetailFallbackCancelled();
        state.setAutoFallback(false);
        VodSourceResume resume = state.getSourceResume();
        if (!state.isSourceDetailRejected() || resume == null || !resume.isSwitchingSources()) {
            if (!state.hasFlags()) host.renderEmptyDetail();
            host.showDetailMessage(message);
            return;
        }
        clearEpisodeEndTimer();
        VodSourceResume.ManualSource source = resume.getUnmatchedSource();
        if (source != null) {
            showUnmatchedSource(resume, source);
        } else {
            state.setSourceResume(null);
            host.clearVodPlayId();
            host.showSourceSwitchFailure(message);
        }
    }

    private void showUnmatchedSource(VodSourceResume resume, VodSourceResume.ManualSource source) {
        resume.selectManualSource();
        if (!fallbackPolicy.isCurrentSource(source.source())) host.prepareSource(source.source());
        bindDetailRequest(host.getVodKey(), host.getVodId());
        host.clearVodPlayId();
        History history = applyDetail(source.detail()).history();
        chooseSourceEpisode(resume, source.flag());
        if (history.isRevSort()) reverseEpisode(true);
    }

    @Nullable
    private VodSourceResume captureSourceResume(boolean sameSite) {
        History history = state.getHistory();
        if (history == null || !host.getHistoryKey().equals(history.getKey()) || history.getVodRemarks().isEmpty()) return null;
        VodPlayRequest request = state.getPlayingRequest();
        Flag flag = state.findFlag(host.getVodKey(), request);
        Episode episode = state.findEpisode(host.getVodKey(), flag, request);
        List<Flag> flags = sameSite && flag != null ? List.of(flag) : state.getFlags();
        return new VodSourceResume(history.getVodName(), state.getDetailYear(), history.getVodRemarks(), history.getPosition(), history.getDuration(), flags, flag, episode, state.isDetailMovie());
    }

    private void chooseSourceEpisode(VodSourceResume resume, Flag flag) {
        clearEpisodeEndTimer();
        resume.chooseEpisode();
        for (Flag item : state.getFlags()) item.toggle(false, null);
        bindFlag(flag);
        String message = resume.isManualSource() ? ResUtil.getString(R.string.play_source_select_episode_manual) : ResUtil.getString(R.string.play_source_select_episode, sourceResumeLabel(resume));
        host.showSourceEpisodeSelection(message);
    }

    private void playSourceEpisode(Flag flag, Episode episode, VodSourceResume resume) {
        bindFlag(flag);
        for (Flag item : state.getFlags()) item.toggle(item == flag, episode);
        host.renderEpisodeSelection(episode);
        VodPlayRequest request = state.createRequest(host.getVodKey(), flag, episode, C.TIME_UNSET);
        resume.bind(request, flag, episode);
        requestPlayer(flag, episode, request);
    }

    boolean isChoosingSourceEpisode() {
        VodSourceResume resume = state.getSourceResume();
        return resume != null && resume.isChoosingEpisode();
    }

    public void onSourcePlaybackReady() {
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.matches(state.getPlayingRequest())) resumeWhenReady(resume, host.getPlayerDuration());
    }

    private void resumeWhenReady(VodSourceResume resume, long duration) {
        if (!canDeliverSourceResume()) return;
        if (duration <= 0 && resume.hasPosition() && !host.isLivePlayback() && !host.isIsoNavigationPlayback()) {
            resume.waitForDuration();
            return;
        }
        if (resume.isSwitchingSources()) fallbackPolicy.cancelMatchingSources();
        state.setSourceResume(null);
        long position = resume.positionFor(duration);
        if (position > 0 && host.canSeekSourceResume(position)) host.seekSourceResume(position);
    }

    private boolean canDeliverSourceResume() {
        return !isEditingSkip() && !host.isHostFinishing() && !host.isSeekPreviewActive() && host.isSourcePlaybackReady();
    }

    private String sourceResumeLabel(VodSourceResume resume) {
        return resume.hasPosition() ? episodePositionLabel(resume.episodeName, resume.position) : resume.episodeName;
    }

    private String episodePositionLabel(String name, long position) {
        return ResUtil.getString(R.string.play_source_position, name, Util.timeMs(position));
    }

    private void cancelSourceResume() {
        fallbackPolicy.cancelMatchingSources();
        state.setSourceResume(null);
    }

    public void search(String keyword) {
        state.clearFailedSources();
        fallbackPolicy.search(keyword, false);
    }

    public void manualSwitchSource() {
        state.clearFailedSources();
        fallbackPolicy.tryNextMatchingSource();
    }

    public void playbackError(String msg) {
        VodSourceResume resume = state.getSourceResume();
        VodPlayRequest request = state.getActiveRequest();
        if (state.isSourceDetailRejected() && request == null || resume != null && resume.isSwitchingSources() && !resume.matches(request)) return;
        Result quality = state.getQuality();
        boolean verification = quality.getSabr() != null && SabrSource.verificationError(host.getNativePlaybackError()) != null;
        if (verification && (state.getPendingRequest() != null || retryVerification(quality))) return;
        if (!verification && resume != null && resume.isSwitchingSources()) {
            rejectSourceEpisode();
            return;
        }
        String direct = verification ? quality.getYouTubeDirectQuality() : null;
        preloader.clear();
        if (isResolvedPlayback()) cancelResolvedPlayback();
        if (direct != null) msg = ResUtil.getString(R.string.error_youtube_quality, msg, direct);
        host.resetPlaybackForError(msg, !verification);
        if (resume != null && !resume.isChoosingEpisode() && state.hasFlags()) {
            state.clearPlayRequest();
            chooseSourceEpisode(resume, state.getFlag());
            host.showDetailMessage(msg);
        }
        if (!verification && (resume == null || !resume.isManualSource())) fallbackPolicy.playbackError();
    }

    private boolean retryVerification(Result quality) {
        VodPlayRequest request = state.getPlayingRequest();
        if (!isCurrentResult(quality) || request == null || !state.hasEpisode() || isResolvedPlayback()) return false;
        if (!verificationRetry.tryAcquire(request.getKey(), request.getId())) return false;
        History history = state.getHistory();
        long position = host.getPlayerPosition();
        if (position > 0 && history != null) history.setPosition(position);
        reloadPlayback();
        return true;
    }

    private boolean isResolvedPlayback() {
        History history = state.getHistory();
        return history != null && SourceUrl.isResolved(history.getEpisodeUrl());
    }

    private void cancelResolvedPlayback() {
        fallbackPolicy.cancelSearch();
        dataSource.cancelContent();
        state.clearPlayRequest();
        Source.get().exit();
    }

    public void playbackEnded() {
        if (host.isHostFinishing() || isEditingSkip()) return;
        VodPlayRequest request = state.getPlayingRequest();
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.isWaitingForDuration(request)) cancelSourceResume();
        else if (resume != null && (request == null || resume.hasPosition() && resume.matches(request))) return;
        if (!handleEpisodeEndTimer()) nextEpisode(true);
    }

    public boolean isEpisodeEndTimerArmed() {
        return state.getEpisodeEndTimer() != null;
    }

    public boolean armEpisodeEndTimer() {
        VodPlayRequest request = state.getPlayingRequest();
        Flag flag = state.findFlag(host.getVodKey(), request);
        Episode episode = state.findEpisode(host.getVodKey(), flag, request);
        if (episode == null) return false;
        state.setEpisodeEndTimer(new VodPlaybackState.EpisodeEndTimer(request, state.getHistory(), uniqueEpisodeName(flag, episode)));
        preloader.clear();
        host.onEpisodeEndTimerChanged(true);
        return true;
    }

    public void cancelEpisodeEndTimer() {
        if (clearEpisodeEndTimer() && state.getPlayingRequest() != null) preloader.update(state.getQuality());
    }

    public boolean clearEpisodeEndTimer() {
        if (!isEpisodeEndTimerArmed()) return false;
        state.setEpisodeEndTimer(null);
        host.onEpisodeEndTimerChanged(false);
        return true;
    }

    private boolean handleEpisodeEndTimer() {
        VodPlaybackState.EpisodeEndTimer timer = state.getEpisodeEndTimer();
        if (timer == null) return false;
        VodPlayRequest request = state.getPlayingRequest();
        if (timer.request() != request) return true;
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.matches(request)) cancelSourceResume();
        host.finishAtEpisodeEnd();
        clearEpisodeEndTimer();
        return true;
    }

    private void updateEpisodeEndTimer(Flag flag, Episode episode, VodPlayRequest request) {
        VodPlaybackState.EpisodeEndTimer timer = state.getEpisodeEndTimer();
        if (timer == null) return;
        VodSourceResume resume = state.getSourceResume();
        History history = state.getHistory();
        String name = uniqueEpisodeName(flag, episode);
        boolean matchedSource = resume != null && resume.matches(request);
        boolean sameEpisode = timer.request().matches(request.getKey(), flag, episode) || !name.isEmpty() && name.equalsIgnoreCase(timer.uniqueName());
        if (matchedSource || history == timer.history() && sameEpisode) state.setEpisodeEndTimer(new VodPlaybackState.EpisodeEndTimer(request, history, name));
        else clearEpisodeEndTimer();
    }

    private String uniqueEpisodeName(Flag flag, Episode episode) {
        String name = episode.getName();
        if (name.isEmpty() || SourceUrl.isResolved(episode.getUrl())) return "";
        return flag.getEpisodes().stream().filter(episode::matchesName).limit(2).count() == 1 ? name : "";
    }

    private boolean isPlaybackResolutionFailed() {
        Result result = state.getQuality();
        return result.hasMsg() && result.getUrl().isEmpty();
    }

    public void replay() {
        if (isChoosingSourceEpisode()) return;
        cancelSourceResume();
        verificationRetry.reset();
        History history = state.getHistory();
        if (history != null) history.setPosition(C.TIME_UNSET);
        if (isResolvedPlayback() || isPlaybackResolutionFailed() || host.isPlayerEmpty()) reloadForReplay();
        else host.replay(openingPositionMs());
    }

    public void refresh() {
        saveCurrentHistory();
        reloadPlayback();
    }

    private void reloadPlayback() {
        preparePlaybackReload();
        requestSelectedEpisode();
    }

    private void reloadForReplay() {
        preparePlaybackReload();
        if (!restoreSelectedEpisode()) return;
        Flag flag = state.getFlag();
        Episode episode = state.getEpisode();
        VodPlayRequest request = state.createRequest(host.getVodKey(), flag, episode, C.TIME_UNSET);
        requestPlayer(flag, episode, request.asReplay());
    }

    private void preparePlaybackReload() {
        preloader.clear();
        host.stopPlaybackForRefresh();
        restorePlaybackSelection(state.getPlayingRequest());
    }

    @Nullable
    public MediaMetadata getPlaybackMetadata() {
        return state.getPlaybackMetadata();
    }

    public void onPlaybackServiceReady() {
        restoreSource();
        if (state.hasSources()) host.renderSources(state.getSources());
        MediaMetadata metadata = getPlaybackMetadata();
        if (metadata != null) host.renderPlaybackMetadata(metadata);
        VodPlayRequest request = state.getPlayingRequest();
        if (request == null) return;
        if (host.hasPlaybackSession()) {
            if (state.getPreload() == null) preloader.update(state.getQuality());
            return;
        }
        restorePlaybackSelection(request);
        requestSelectedEpisode();
    }

    private void requestSelectedEpisode() {
        if (restoreSelectedEpisode()) requestPlayer(state.getFlag(), state.getEpisode(), C.TIME_UNSET, null);
    }

    private boolean restoreSelectedEpisode() {
        if (isChoosingSourceEpisode()) return false;
        History history = state.getHistory();
        if (state.hasFlags() && history != null && SourceUrl.isResolved(history.getEpisodeUrl())) return selectSavedEpisodeForPlayback(history);
        return state.hasEpisode() && state.getEpisode().isSelected();
    }

    public void nextEpisode(boolean notify) {
        boolean reversed = state.getHistory() != null && state.getHistory().isRevPlay();
        moveEpisode(reversed ? -1 : 1, notify, reversed);
    }

    public void prevEpisode(boolean notify) {
        boolean reversed = state.getHistory() != null && state.getHistory().isRevPlay();
        moveEpisode(reversed ? 1 : -1, notify, reversed);
    }

    private void moveEpisode(int offset, boolean notify, boolean reversed) {
        if (!state.hasEpisode() || !state.getEpisode().isSelected() || isChoosingSourceEpisode()) return;
        Episode item = state.getRelativeEpisode(offset);
        if (!item.isSelected()) selectEpisode(item);
        else if (notify && offset > 0) host.showNoNext(reversed);
        else if (notify) host.showNoPrev(reversed);
    }

    public void reverseEpisode(boolean scroll) {
        if (!state.hasFlags()) return;
        for (Flag flag : state.getFlags()) reverseEpisodes(flag);
        host.renderReverseEpisodes(state.getFlag().getEpisodes(), scroll);
        if (state.getPlayingRequest() != null) preloader.update(state.getQuality());
    }

    private void reverseEpisodes(Flag flag) {
        List<Episode> episodes = flag.getEpisodes();
        int position = flag.getPosition();
        Collections.reverse(episodes);
        if (position >= 0 && position < episodes.size()) flag.setPosition(episodes.size() - position - 1);
    }

    private void saveCurrentHistory() {
        if (state.getPlayingRequest() == null || !host.canTrackPlaybackProgress()) historyPolicy.save(currentHistory(), false);
        else saveHistory(false, System.currentTimeMillis(), host.getPlayerPosition(), host.getPlayerDuration());
    }

    public void saveHistory(boolean exit, long time, long position, long duration) {
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.isWaitingForDuration(state.getPlayingRequest())) return;
        History history = exit ? historyForExit() : currentHistory();
        if (host.isLivePlayback()) historyPolicy.saveVisit(history, exit, time);
        else if (host.isIsoNavigationPlayback()) historyPolicy.saveDiscVisit(history, exit, time);
        else if (isEditingSkip()) historyPolicy.saveProgress(history, exit, time, skipEditor.getOriginalPosition(), skipEditor.getDuration(), true);
        else historyPolicy.saveProgress(history, exit, time, position, duration, true);
    }

    public void onPlayingChanged(boolean playing) {
        if (!isEditingSkip()) preloader.onPlayingChanged(playing);
    }

    public void onPlaybackSeek() {
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.isWaitingForDuration(state.getPlayingRequest())) cancelSourceResume();
        onPlayingChanged(host.isPlayerPlaying());
    }

    public void onPositionDiscontinuity(Player.PositionInfo oldPosition, Player.PositionInfo newPosition, int reason) {
        if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) return;
        if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) onPlaybackSeek();
        else if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) applyRepeatOpening(oldPosition, newPosition);
    }

    private void applyRepeatOpening(Player.PositionInfo oldPosition, Player.PositionInfo newPosition) {
        if (isEditingSkip() || state.getPlayingRequest() == null || oldPosition.adGroupIndex != C.INDEX_UNSET || newPosition.adGroupIndex != C.INDEX_UNSET) return;
        History history = currentHistory();
        long opening = history == null ? 0 : history.getOpening();
        if (opening <= 0 || opening <= newPosition.positionMs || opening >= oldPosition.positionMs) return;
        Player player = getRepeatingPlayer();
        int index = newPosition.mediaItemIndex;
        if (player != null && player.getCurrentMediaItemIndex() == index && player.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM) && player.getCurrentPosition() < opening) player.seekTo(index, opening);
    }

    @Nullable
    private Player getRepeatingPlayer() {
        Player player = host.getNativeSkipPlayer();
        return player != null && player.getRepeatMode() == Player.REPEAT_MODE_ONE ? player : null;
    }

    public void bindNativeSkip() {
        if (isEditingSkip()) return;
        VodPlayRequest request = state.getPlayingRequest();
        Player source = request == null ? null : host.getNativeSkipPlayer();
        if (isObservingNativeSkip(source)) return;
        releaseNativeSkip();
        if (source == null) return;
        List<Region<SkipSegment>> regions = getNativeSkipRegions();
        if (!regions.isEmpty()) nativeSkipObserver = new PlaybackRegionObserver<>(source, Clock.DEFAULT, regions, segment -> onNativeSkip(source, request, segment));
    }

    private boolean isObservingNativeSkip(Player player) {
        return nativeSkipObserver != null && nativeSkipObserver.isObserving(player);
    }

    private List<Region<SkipSegment>> getNativeSkipRegions() {
        List<Region<SkipSegment>> regions = new ArrayList<>();
        History history = currentHistory();
        for (SkipSegment segment : state.getQuality().getSkipSegments()) {
            if (!VodSkipPolicy.isEnabled(history, segment)) continue;
            long end = segment.isToEnd() ? C.TIME_UNSET : segment.getEnd();
            regions.add(new Region<>(segment.getStart(), end, segment));
        }
        return regions;
    }

    private boolean onNativeSkip(Player source, VodPlayRequest request, SkipSegment segment) {
        if (state.getPlayingRequest() != request || source != host.getNativeSkipPlayer()) return false;
        if (isScrubbing(source)) return false;
        History history = currentHistory();
        long duration = host.getPlayerDuration();
        if (isFixedEndingReached(history, source.getCurrentPosition(), duration)) return false;
        if (segment.isToEnd()) return skipToEnd(history, duration);
        host.seekPlayback(segment.getEnd());
        return true;
    }

    public void onTimeChanged(long time, long position, long duration) {
        VodPlayRequest request = state.getPlayingRequest();
        if (request == null || isEditingSkip()) return;
        Player source = host.getNativeSkipPlayer();
        if (isScrubbing(source)) return;
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.matches(request)) {
            resumeWhenReady(resume, duration);
            return;
        }
        preloader.onTimeChanged();
        History history = currentHistory();
        historyPolicy.updateProgress(history, time, position, duration);
        if (isFixedEndingReached(history, position, duration)) {
            if (!host.isPlaybackEndingManaged()) skipFixedEnding(history, duration, request);
            return;
        }
        manualEndingTriggered = false;
        if (!isObservingNativeSkip(source)) skipSegment(history, position, duration, request);
    }

    private boolean isScrubbing(@Nullable Player source) {
        return host.isSeekPreviewActive() || source != null && source.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_SCRUBBING;
    }

    private static boolean isFixedEndingReached(History history, long position, long duration) {
        long ending = history == null ? 0 : history.getEnding();
        return ending > 0 && ending < duration && position >= duration - ending;
    }

    private void skipFixedEnding(History history, long duration, VodPlayRequest request) {
        if (manualEndingTriggered) return;
        boolean triggered = skipToEnd(history, duration);
        if (state.getPlayingRequest() == request) manualEndingTriggered = triggered;
    }

    private void skipSegment(History history, long position, long duration, VodPlayRequest request) {
        SkipSegment segment = VodSkipPolicy.activeSegment(history, state.getQuality(), position);
        if (segment == null) {
            activeSkip = null;
            return;
        }
        if (segment == activeSkip) return;
        if (!segment.isToEnd()) {
            activeSkip = segment;
            host.seekPlayback(segment.getEnd());
            return;
        }
        if (skipToEnd(history, duration) && state.getPlayingRequest() == request) activeSkip = segment;
    }

    private boolean skipToEnd(History history, long duration) {
        if (host.isHostFinishing() || handleEpisodeEndTimer()) return true;
        if (!state.hasEpisode()) return false;
        boolean reversed = history != null && history.isRevPlay();
        if (getRepeatingPlayer() == null && !state.getRelativeEpisode(reversed ? -1 : 1).isSelected()) {
            nextEpisode(false);
            return true;
        }
        if (duration <= 0) return false;
        host.seekPlayback(duration);
        return true;
    }

    public long startPositionMs() {
        History history = state.getHistory();
        VodSourceResume resume = state.getSourceResume();
        boolean pending = resume != null && resume.matches(state.getPlayingRequest()) && resume.hasPosition();
        return VodSkipPolicy.startPositionMs(history, state.getQuality(), history == null || pending ? C.TIME_UNSET : history.getPosition());
    }

    public long openingPositionMs() {
        return Math.max(0, VodSkipPolicy.openingPositionMs(state.getHistory(), state.getQuality()));
    }

    private History currentHistory() {
        History history = state.getHistory();
        if (history != null) lastHistory = history;
        return history;
    }

    private History historyForExit() {
        History history = currentHistory();
        return history == null ? lastHistory : history;
    }

    public void onPreloadResult(PlaybackResult<VodPlayRequest> preload) {
        preloader.onResult(preload);
    }

    @Nullable
    public VodSkipEditor beginSkipEdit(PlayerManager manager, boolean opening) {
        VodPlayRequest request = state.getPlayingRequest();
        Player player = host.getNativeSkipPlayer();
        if (skipEditor != null || request == null || state.getHistory() == null || player == null || manager.getPlayer() != player) return null;
        if (!canEditSkip(manager, player, request)) return null;
        long position = manager.getPosition();
        long duration = manager.getDuration();
        if (position > duration || !(opening ? manager.canSetOpening(position, duration) : manager.canSetEnding(position, duration))) return null;
        skipEditor = new VodSkipEditor(manager, opening, position, duration, () -> state.getPlayingRequest() == request && host.getNativeSkipPlayer() == player);
        releaseNativeSkip();
        preloader.onPlayingChanged(false);
        skipEditor.begin();
        return skipEditor;
    }

    private boolean canEditSkip(PlayerManager manager, Player player, VodPlayRequest request) {
        VodSourceResume resume = state.getSourceResume();
        if (resume != null && resume.matches(request)) return false;
        int playbackState = player.getPlaybackState();
        return (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING) && !player.isPlayingAd() && manager.canSeek() && !isScrubbing(player);
    }

    private boolean isEditingSkip() {
        return skipEditor != null && skipEditor.isCurrent();
    }

    public void finishSkipEdit(VodSkipEditor editor, @Nullable LongConsumer save) {
        finishSkipEdit(editor, save, false);
    }

    public void resetSkipEdit(VodSkipEditor editor, LongConsumer save) {
        finishSkipEdit(editor, save, true);
    }

    private void finishSkipEdit(VodSkipEditor editor, @Nullable LongConsumer save, boolean reset) {
        if (skipEditor != editor) return;
        boolean savePosition = save != null && !reset;
        long originalPosition = editor.getOriginalPosition();
        long position = savePosition ? editor.getPosition() : originalPosition;
        long resumePosition = editor.isOpening() ? position : originalPosition;
        try {
            editor.endPreview(resumePosition, savePosition);
            if (save == null || !editor.isCurrent()) return;
            save.accept(reset ? History.AUTO_SKIP : editor.getValue(position));
            historyPolicy.saveProgress(currentHistory(), false, System.currentTimeMillis(), resumePosition, editor.getDuration(), true);
        } finally {
            restoreSkipPlayback(editor);
        }
        if (savePosition && !editor.isOpening() && editor.isCurrent()) skipFixedEnding(currentHistory(), editor.getDuration(), state.getPlayingRequest());
    }

    private void restoreSkipPlayback(VodSkipEditor editor) {
        editor.restorePlayback();
        skipEditor = null;
        if (!editor.isCurrent()) return;
        bindNativeSkip();
        onPlayingChanged(host.isPlayerPlaying());
    }

    public void setOpening(long opening) {
        if (state.getHistory() != null) state.getHistory().setOpening(opening);
        activeSkip = null;
        preloader.onOpeningChanged();
        releaseNativeSkip();
        bindNativeSkip();
    }

    public void setEnding(long ending) {
        if (state.getHistory() != null) state.getHistory().setEnding(ending);
        clearSkipState();
        host.setPlaybackEnding(ending);
        bindNativeSkip();
    }

    public void setScale(int scale) {
        if (state.getHistory() != null) state.getHistory().setScale(scale);
    }

    public void setSpeed(float speed) {
        History history = state.getHistory();
        if (history == null || !host.getHistoryKey().equals(history.getKey()) || history.getSpeed() == speed) return;
        history.setSpeed(speed);
        historyPolicy.saveCurrent(history);
    }

    public void setRevSort(boolean revSort) {
        if (state.getHistory() != null) state.getHistory().setRevSort(revSort);
    }

    public void setRevPlay(boolean revPlay) {
        if (state.getHistory() != null) state.getHistory().setRevPlay(revPlay);
        if (state.getPlayingRequest() != null) preloader.update(state.getQuality());
    }

    private void detailUnavailable(@Nullable Result result) {
        if (!host.getVodPlayId().isEmpty()) {
            if (!state.hasFlags()) host.renderEmptyDetail();
            showMissingEpisode(state.getHistory(), R.string.error_episode_not_found);
        } else if (result == null) {
            if (host.isFromCollect()) host.finishVod();
            else fallbackDetail();
        } else if (result.getList().isEmpty() && (result.hasMsg() || host.isFromCollect())) {
            host.finishVod();
        } else if (state.hasFlags()) {
            keepCurrentDetail();
        } else if (host.isSiteChangeable()) {
            fallbackDetail();
        } else {
            host.renderEmptyDetail();
        }
    }

    private void restoreSource() {
        if (lastHistory != null || !state.isDetailRequested(host.getVodKey(), host.getVodId())) return;
        if (state.hasFlags()) {
            keepCurrentDetail();
        } else if (state.isSourceDetailRejected()) {
            if (state.getSourceResume() == null) host.renderEmptyDetail();
            else fallbackPolicy.tryNextMatchingSource();
        }
    }

    private void keepCurrentDetail() {
        host.onDetailFallbackCancelled();
        Vod item = state.getDetail();
        History history = state.getHistory();
        if (lastHistory != null || item == null || history == null) return;
        renderDetail(item, history);
        Flag flag = state.getFlag();
        if (isChoosingSourceEpisode()) {
            chooseSourceEpisode(state.getSourceResume(), flag);
            return;
        }
        host.renderFlagSelection(flag);
        host.renderEpisodes(flag.getEpisodes());
        if (state.hasEpisode() && state.getEpisode().isSelected()) host.renderEpisodeSelection(state.getEpisode());
        if (state.getPlayingRequest() != null) renderPlaybackInfo(state.getQuality());
    }

    private void fallbackDetail() {
        String name = host.getVodName();
        if (name.isEmpty()) {
            host.renderEmptyDetail();
        } else {
            host.renderFallbackName(name);
            host.onDetailFallbackScheduled();
            fallbackPolicy.tryNextMatchingSource();
        }
    }

    private void detailLoaded(Vod item, Flag first) {
        if (item == state.getDetail() && state.hasFlags() && host.getVodPlayId().isEmpty()) {
            keepCurrentDetail();
            return;
        }
        VodPlayRequest activeRequest = state.getActiveRequest();
        VodSourceResume resume = state.getSourceResume();
        boolean openingDetail = state.isOpeningDetail();
        Selection selection = applyDetail(item);
        if (resume != null && resume.isChoosingEpisode()) restoreSourceEpisodeSelection(resume, first, selection.history());
        else if (resume != null && resume.matches(activeRequest) && findEpisode(activeRequest) == null) restoreMissingSourceEpisode(resume, first, selection.history());
        else restoreDetail(activeRequest, selection, openingDetail);
    }

    private void restoreMissingSourceEpisode(VodSourceResume resume, Flag first, History history) {
        if (resume.isSwitchingSources()) {
            rejectSourceEpisode();
            return;
        }
        state.clearPlayRequest();
        preloader.clear();
        dataSource.cancelPlaybackContent();
        host.stopPlaybackForRefresh();
        restoreSourceEpisodeSelection(resume, first, history);
    }

    private void restoreSourceEpisodeSelection(VodSourceResume resume, Flag first, History history) {
        host.clearVodPlayId();
        chooseSourceEpisode(resume, first);
        if (history.isRevSort()) reverseEpisode(true);
    }

    private Selection applyDetail(Vod item) {
        item.checkPic(host.getVodPic());
        item.checkName(host.getVodName());
        List<Flag> flags = item.getFlags();
        if (host.getVodPlayId().isEmpty()) for (Flag flag : flags) restoreExpandedEpisodes(flag);
        state.setFlags(flags);
        Selection selection = findHistory(item);
        state.setDetail(item);
        History history = selection.history();
        state.setHistory(history);
        if (state.getSourceResume() == null || state.getActiveRequest() != null) restoreSavedEpisode(history);
        renderDetail(item, history);
        host.onDetailFallbackCancelled();
        return selection;
    }

    private void renderDetail(Vod item, History history) {
        lastHistory = history;
        host.renderDetail(item, history);
        host.renderFlags(state.getFlags());
        host.renderHistory(history);
    }

    private Selection findHistory(Vod item) {
        String key = host.getHistoryKey();
        History history = host.takeCastHistory();
        History current = state.getHistory();
        if (history == null && current != null && key.equals(current.getKey())) history = current;
        boolean hasPlayId = !host.getVodPlayId().isEmpty();
        String mark = hasPlayId ? "" : host.getVodMark();
        return historyPolicy.findOrCreate(key, mark, item, history, state.isOpeningDetail() && !hasPlayId && mark.isEmpty());
    }

    private void restoreExpandedEpisodes(Flag flag) {
        Flag previous = findFlag(flag);
        if (previous == null || previous == flag) return;
        for (int i = flag.getEpisodes().size() - 1; i >= 0; i--) restoreExpandedEpisode(flag, previous, i);
    }

    private void restoreExpandedEpisode(Flag flag, Flag previous, int position) {
        String id = flag.getEpisodes().get(position).getUrl();
        if (SourceUrl.isResolved(id)) return;
        List<Episode> episodes = previous.getEpisodes().stream().filter(episode -> SourceUrl.isResolved(episode.getUrl()) && SourceUrl.original(episode.getUrl()).equals(id)).collect(Collectors.toCollection(ArrayList::new));
        if (episodes.isEmpty()) return;
        if (state.getHistory() != null && state.getHistory().isRevSort()) Collections.reverse(episodes);
        flag.getEpisodes().remove(position);
        flag.getEpisodes().addAll(position, episodes);
    }

    private void restoreSavedEpisode(History history) {
        if (!host.getVodPlayId().isEmpty() || !host.getVodMark().isEmpty()) return;
        String saved = history.getEpisodeUrl();
        Flag flag = state.getFlags().stream().filter(item -> item.getFlag().equals(history.getVodFlag())).findFirst().orElse(null);
        if (flag == null) return;
        for (int i = 0; i < flag.getEpisodes().size(); i++) if (restoreResolvedSelection(flag, history, saved, i)) return;
    }

    private boolean restoreResolvedSelection(Flag flag, History history, String saved, int position) {
        Episode episode = flag.getEpisodes().get(position);
        String selected = SourceUrl.restore(saved, episode.getUrl());
        if (selected == null) return false;
        history.setEpisodeUrl(selected);
        flag.getEpisodes().set(position, Episode.create(history.getVodRemarks(), episode.getDesc(), selected));
        return true;
    }

    private void restoreDetail(VodPlayRequest activeRequest, Selection selection, boolean openingDetail) {
        History history = selection.history();
        if (!host.getVodPlayId().isEmpty()) requestPlayId(history);
        else if (restorePlaybackSelection(activeRequest)) publishPlaybackMetadata(state.getEpisode());
        else restoreHistorySelection(selection, openingDetail);
        if (history.isRevSort()) reverseEpisode(true);
        if (state.getPlayingRequest() != null && !host.hasPlaybackSession()) requestSelectedEpisode();
    }

    private void restoreHistorySelection(Selection selection, boolean openingDetail) {
        History history = selection.history();
        String mark = host.getVodMark();
        if (!mark.isEmpty()) {
            restoreMatchedEpisode(EpisodeIdentity.findNamed(state.getFlags(), Trans.s2t(mark), history.getVodName()));
            return;
        }
        if (openingDetail && selection.resume() != null) {
            resumeFromHistory(selection.resume());
            return;
        }
        Flag flag = findFlag(history.getFlag());
        boolean resolved = SourceUrl.isResolved(history.getEpisodeUrl());
        if (resolved && (flag == null || !flag.isBlockedByMissingNewPipe())) {
            if (selectSavedEpisodeForPlayback(history)) requestPlayer(state.getFlag(), state.getEpisode(), C.TIME_UNSET, null);
            return;
        }
        if (openingDetail && !resolved && restoreOpeningEpisode(flag, history)) return;
        if (flag == null || flag.getEpisodes().isEmpty()) {
            restoreMatchedEpisode(EpisodeIdentity.findSaved(state.getFlags(), history));
        } else {
            activateFlag(flag);
            seamless(flag);
        }
    }

    private void resumeFromHistory(History.Resume saved) {
        state.getHistory().selectEpisode(saved.flag(), saved.episode());
        VodSourceResume resume = new VodSourceResume(state.getDetail(), saved);
        prepareLineResume(resume);
        playSourceEpisode(saved.flag(), saved.episode(), resume);
    }

    private boolean restoreOpeningEpisode(@Nullable Flag flag, History history) {
        if (history.getPosition() <= 0) return playOnlyEpisode();
        Match match = EpisodeIdentity.findSaved(state.getFlags(), history);
        if (match != null) {
            history.selectEpisode(match.flag(), match.episode());
            selectMatchedEpisode(match.flag(), match.episode());
        } else {
            showEpisodeSelection(flag);
        }
        return true;
    }

    private boolean playOnlyEpisode() {
        Flag only = null;
        for (Flag flag : state.getFlags()) {
            if (flag.getEpisodes().isEmpty()) continue;
            if (only != null || flag.getEpisodes().size() > 1) return false;
            only = flag;
        }
        if (only == null) return false;
        selectMatchedEpisode(only, only.getEpisodes().get(0));
        return true;
    }

    private void restoreMatchedEpisode(@Nullable Match match) {
        if (match == null) {
            showEpisodeSelection(null);
        } else {
            activateFlag(match.flag());
            selectEpisodeForPlayback(match.episode());
        }
    }

    private boolean selectSavedEpisodeForPlayback(History history) {
        VodPlayRequest request = VodPlayRequest.create(host.getVodKey(), history.getFlag(), history.getEpisode());
        if (restorePlaybackSelection(request)) return true;
        showMissingEpisode(history, R.string.error_episode_missing);
        return false;
    }

    private void requestPlayId(History history) {
        String value = host.getVodPlayId();
        Flag preferred = resolveFlag(history.getFlag());
        if (selectPlayId(preferred, value)) return;
        for (Flag flag : state.getFlags()) if (flag != preferred && selectPlayId(flag, value)) return;
        Match match = EpisodeIdentity.findNamed(state.getFlags(), Trans.s2t(value), history.getVodName());
        if (match == null) showMissingEpisode(history, R.string.error_episode_not_found);
        else selectMatchedEpisode(match.flag(), match.episode());
    }

    private boolean selectPlayId(Flag flag, String value) {
        Episode episode = flag.findById(value);
        if (episode == null) return false;
        selectMatchedEpisode(flag, episode);
        return true;
    }

    private void selectMatchedEpisode(Flag flag, Episode episode) {
        bindFlag(flag);
        selectEpisodeForPlayback(episode);
    }

    private void showMissingEpisode(History history, int message) {
        if (history != null && state.hasFlags()) {
            Flag flag = getAvailableFlag(resolveFlag(history.getFlag()));
            if (flag != null) bindFlag(flag);
        }
        preloader.clear();
        cancelResolvedPlayback();
        host.resetPlaybackForError(ResUtil.getString(message), true);
    }

    private boolean restorePlaybackSelection(VodPlayRequest request) {
        Flag flag = state.findFlag(host.getVodKey(), request);
        Episode episode = state.findEpisode(host.getVodKey(), flag, request);
        if (flag == null || episode == null) return false;
        for (Flag item : state.getFlags()) item.setSelected(flag);
        for (Flag item : state.getFlags()) item.toggle(item == flag, episode);
        historyPolicy.updateEpisode(state.getHistory(), flag, episode);
        host.renderFlagSelection(flag);
        host.renderEpisodes(flag.getEpisodes());
        host.renderEpisodeSelection(episode);
        host.renderQualityVisible(hasQualityRow(state.getQuality()));
        return true;
    }

    private void requestPlayer(Flag flag, Episode episode, long startPositionMs, @Nullable VodPlayRequest.YouTubeQuality youTubeQuality) {
        VodPlayRequest request = state.createRequest(host.getVodKey(), flag, episode, startPositionMs);
        requestPlayer(flag, episode, youTubeQuality == null ? request : request.withYouTubeQuality(youTubeQuality));
    }

    private void requestPlayer(Flag flag, Episode episode, VodPlayRequest request) {
        VodSourceResume resume = state.getSourceResume();
        boolean sourcePlayback = resume != null && resume.matches(request);
        if (!sourcePlayback) cancelSourceResume();
        updateEpisodeEndTimer(flag, episode, request);
        clearSkipState();
        historyPolicy.updateEpisode(state.getHistory(), flag, episode);
        state.setPendingRequest(request);
        publishPlaybackMetadata(episode);
        dataSource.playerContent(request);
        host.onPlaybackRequested();
    }

    private Episode findEpisode(VodPlayRequest request) {
        return state.findEpisode(host.getVodKey(), request);
    }

    private MediaMetadata publishPlaybackMetadata(Episode episode) {
        History history = state.getHistory();
        Result result = state.getPlayingRequest() == null ? null : state.getQuality();
        Flag flag = state.getFlag();
        VodPlaybackInfo.update(history, flag, episode);
        MediaMetadata metadata = VodPlaybackMedia.metadata(history, flag, episode, result);
        state.setPlaybackMetadata(metadata);
        host.renderPlaybackMetadata(metadata);
        return metadata;
    }

    private void seamless(Flag flag) {
        History history = state.getHistory();
        Episode episode = findHistoryEpisode(flag, history);
        host.renderQualityVisible(episode != null && episode.isSelected() && hasQualityRow(state.getQuality()));
        if (episode == null) {
            if (!flag.getEpisodes().isEmpty()) {
                clearEpisodeEndTimer();
                showEpisodeSelection();
            }
        } else if (!episode.isSelected() || state.getActiveRequest() == null) {
            if (!resumeOnLine(flag, episode)) selectEpisodeForPlayback(episode);
        }
    }

    @Nullable
    private Episode findHistoryEpisode(Flag flag, History history) {
        if (history == null) return null;
        Match match = EpisodeIdentity.findSaved(List.of(flag), history);
        return match == null ? null : match.episode();
    }

    private void showEpisodeSelection(@Nullable Flag preferred) {
        Flag flag = getAvailableFlag(preferred);
        if (flag == null) return;
        activateFlag(flag);
        showEpisodeSelection();
    }

    private void showEpisodeSelection() {
        History history = state.getHistory();
        if (history != null && !history.getVodRemarks().isEmpty() && history.getPosition() > 0) {
            String previous = episodePositionLabel(history.getVodRemarks(), history.getPosition());
            host.showDetailMessage(ResUtil.getString(R.string.play_source_select_episode, previous));
        } else {
            host.showDetailMessage(ResUtil.getString(R.string.error_episode_missing));
        }
    }

    private boolean continueSourceOnLine(Flag flag) {
        VodSourceResume resume = state.getSourceResume();
        if (resume == null || !resume.matches(state.getActiveRequest())) return false;
        if (resume.isManualSource()) {
            prepareLineResume(resume);
            chooseSourceEpisode(resume, flag);
            return true;
        }
        Match match = matchSourceLine(flag, resume);
        resume.clearUnmatchedSource();
        resume.loadDetail();
        prepareLineResume(resume);
        if (match == null) chooseSourceEpisode(resume, flag);
        else playSourceEpisode(flag, match.episode(), resume);
        return true;
    }

    private boolean resumeOnLine(Flag flag, Episode episode) {
        if (state.getPlayingRequest() == null) return false;
        saveCurrentHistory();
        VodSourceResume resume = captureSourceResume(true);
        if (resume == null || !resume.hasPosition()) return false;
        Match match = matchSourceLine(flag, resume);
        if (match == null || match.episode() != episode) return false;
        prepareLineResume(resume);
        playSourceEpisode(flag, episode, resume);
        return true;
    }

    @Nullable
    private Match matchSourceLine(Flag flag, VodSourceResume resume) {
        History history = state.getHistory();
        return history == null ? null : resume.match(history.getVodName(), state.getDetailYear(), List.of(flag), "");
    }

    private void prepareLineResume(VodSourceResume resume) {
        if (state.getPendingRequest() != null) dataSource.cancelPlaybackContent();
        preloader.clear();
        state.clearPlayRequest();
        state.setSourceResume(resume);
        host.stopPlaybackForEpisodeTransition();
    }

    private void mergeFlag(Flag activated, Flag item, boolean reverse) {
        Flag target = findFlag(item);
        if (target == null) {
            if (reverse) reverseEpisodes(item);
            state.getFlags().add(item);
        } else {
            restoreExpandedEpisodes(item);
            target.mergeEpisodes(item.getEpisodes(), reverse);
            if (target.equals(activated)) host.renderEpisodes(target.getEpisodes());
        }
    }

    private Flag resolveFlag(Flag item) {
        Flag flag = findFlag(item);
        return flag == null ? state.getFlags().get(0) : flag;
    }

    @Nullable
    private Flag getAvailableFlag(@Nullable Flag flag) {
        return flag == null || flag.getEpisodes().isEmpty() ? Flag.firstWithEpisodes(state.getFlags()) : flag;
    }

    private Flag findFlag(Flag item) {
        if (item != null) for (Flag flag : state.getFlags()) if (flag.equals(item)) return flag;
        return null;
    }

    private boolean cannotApply(PlaybackResult<VodPlayRequest> playback) {
        VodPlayRequest pending = state.getPendingRequest();
        VodPlayRequest request = playback.request();
        if (host.isHostFinishing() || pending == null || request == null) return true;
        return pending != request || findEpisode(request) == null || !request.accepts(playback.result());
    }
}
