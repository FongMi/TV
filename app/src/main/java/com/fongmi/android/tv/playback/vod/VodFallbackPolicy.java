package com.fongmi.android.tv.playback.vod;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.utils.ResUtil;

import java.util.List;

class VodFallbackPolicy {

    private final VodPlaybackController controller;
    private final VodPlaybackState state;
    private final VodPlaybackHost host;
    private final VodDataSource dataSource;
    private SourceSearch sourceSearch;

    VodFallbackPolicy(VodPlaybackController controller, VodPlaybackState state, VodPlaybackHost host, VodDataSource dataSource) {
        this.controller = controller;
        this.state = state;
        this.host = host;
        this.dataSource = dataSource;
    }

    void playbackError() {
        if (!host.isSiteChangeable()) return;
        if (!controller.isChoosingSourceEpisode() && fallbackToNextLine()) return;
        if (state.isAutoFallback() || state.getSources().stream().noneMatch(this::canSwitchTo)) tryNextMatchingSource();
    }

    void tryNextMatchingSource() {
        if (host.isHostFinishing()) return;
        if (sourceSearch != null && !sourceSearch.matching) cancelSearch();
        state.getSources().removeIf(item -> !canSwitchTo(item));
        if (state.hasSources()) {
            if (sourceSearch != null) sourceSearch.waiting = false;
            nextSource();
        } else if (sourceSearch == null) {
            search(host.getVodName(), true);
        } else if (sourceSearch.complete) {
            host.renderSources(state.getSources());
            controller.sourceSwitchFailed();
        } else {
            sourceSearch.waiting = true;
        }
    }

    void search(String keyword, boolean matching) {
        SourceSearch search = new SourceSearch(keyword, matching);
        sourceSearch = search;
        state.setSources(List.of());
        state.setAutoFallback(matching);
        host.renderSources(state.getSources());
        List<Site> sites = VodConfig.get().getSites().stream().filter(site -> (!matching || site.isChangeable()) && site.isSearchable()).toList();
        dataSource.searchSources(sites, keyword, search::onResult, search::onComplete);
    }

    void cancelSearch() {
        SourceSearch search = sourceSearch;
        sourceSearch = null;
        if (search != null && !search.complete) dataSource.stopSearch();
    }

    void cancelMatchingSources() {
        if (sourceSearch != null && sourceSearch.matching) cancelSearch();
    }

    private boolean fallbackToNextLine() {
        for (int position = state.getFlagPosition() + 1; position < state.getFlags().size(); position++) {
            Flag flag = state.getFlags().get(position);
            if (flag.getEpisodes().isEmpty()) continue;
            host.showSwitchLine(flag);
            controller.selectFlag(flag);
            return true;
        }
        return false;
    }

    private void nextSource() {
        Vod item = state.removeFirstSource();
        host.onDetailFallbackCancelled();
        host.renderSources(state.getSources());
        host.showSwitchSource(item);
        state.addFailedSource(host.getVodKey(), host.getVodId());
        controller.fallbackSource(item);
    }

    boolean isCurrentSource(Vod item) {
        return host.getVodKey().equals(item.getSiteKey()) && host.getVodId().equals(item.getId());
    }

    private boolean canSwitchTo(Vod item) {
        if (item.isFolder() || item.getSite() == null || !item.getSite().isChangeable()) return false;
        if (isCurrentSource(item) || state.hasFailedSource(item) || !item.getName().equals(host.getVodName())) return false;
        VodSourceResume resume = state.getSourceResume();
        return resume == null || !resume.isOriginalSource(item);
    }

    private final class SourceSearch {

        private final String keyword;
        private final boolean matching;
        private boolean waiting;
        private boolean complete;

        private SourceSearch(String keyword, boolean matching) {
            this.keyword = keyword;
            this.matching = matching;
            this.waiting = matching;
        }

        private boolean isActive() {
            return sourceSearch == this && !complete && !host.isHostFinishing();
        }

        private boolean matches(Vod item) {
            if (matching) return canSwitchTo(item);
            return !isCurrentSource(item) && !state.hasFailedSource(item) && item.getName().contains(keyword);
        }

        private void onResult(Result result) {
            if (!isActive()) return;
            List<Vod> sources = state.getSources();
            int size = sources.size();
            for (Vod item : result.getList()) if (matches(item)) sources.add(item);
            if (size == sources.size()) return;
            if (waiting) tryNextMatchingSource();
            else host.renderSources(sources);
        }

        private void onComplete() {
            if (!isActive()) return;
            complete = true;
            if (waiting) tryNextMatchingSource();
            else if (!matching && !state.hasSources()) host.showDetailMessage(ResUtil.getString(R.string.error_empty));
        }
    }
}
