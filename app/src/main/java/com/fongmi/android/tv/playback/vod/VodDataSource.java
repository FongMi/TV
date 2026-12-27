package com.fongmi.android.tv.playback.vod;

import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;

import java.util.List;
import java.util.function.Consumer;

public interface VodDataSource {

    void detailContent(String key, String id);

    void detailContent(String key, String id, boolean builtin);

    void cancelContent();

    default void cancelPlaybackContent() {
        cancelContent();
    }

    void playerContent(VodPlayRequest request);

    void resolveContent(VodPlayRequest request, Result result);

    void preloadContent(VodPlayRequest request);

    void cancelPreloadContent();

    void stopSearch();

    void searchSources(List<Site> sites, String keyword, Consumer<Result> onResult, Runnable onComplete);
}
