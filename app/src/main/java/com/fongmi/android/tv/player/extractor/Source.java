package com.fongmi.android.tv.player.extractor;

import android.net.Uri;

import com.fongmi.android.tv.api.loader.BaseLoader;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.utils.SourceUrl;
import com.fongmi.android.tv.utils.TorrentUrl;
import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.RuntimeModule;
import com.github.catvod.utils.Task;
import com.github.catvod.utils.UriUtil;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public class Source {

    private final List<Extractor> extractors;
    private final Thunder thunder;
    private long sequence;
    private long playbackSequence;
    private int active;

    public Source() {
        thunder = new Thunder();
        extractors = List.of(new Push(), new Video(), new WebView(), new Strm(), thunder, new TVBus(), new YouTube());
    }

    public static Source get() {
        return Loader.INSTANCE;
    }

    public static boolean isBuiltin(String url) {
        if (url == null) return false;
        url = url.trim();
        for (int i = 0; i < url.length(); i++) if (Character.isWhitespace(url.charAt(i))) return false;
        Uri uri = UriUtil.uri(url);
        return switch (UriUtil.scheme(uri)) {
            case "video" -> url.regionMatches(true, 0, "video://", 0, 8);
            case "webview" -> UrlUtil.isWebView(url);
            case "magnet", "thunder", "ed2k", "ftp" -> true;
            case "http", "https" -> YouTube.isYouTube(uri) || Thunder.Parser.match(url);
            case "file" -> Thunder.Parser.match(url);
            default -> false;
        };
    }

    public static boolean isPush(String url) {
        return url != null && url.regionMatches(true, 0, "push://", 0, 7);
    }

    private Extractor getExtractor(Uri uri) {
        return extractors.stream().filter(extractor -> extractor.match(uri)).findFirst().orElse(null);
    }

    public boolean canPreload(Uri uri) {
        return !SourceUrl.isResolved(uri.toString()) && getExtractor(uri) == null;
    }

    public void resolvePreload(Result result) throws Exception {
        if (result.hasMsg()) return;
        BaseLoader.get().requireProxy(result.getRealUrl());
        Uri uri = result.getUrl().uri();
        if (!YouTube.isYouTube(uri) || !(getExtractor(uri) instanceof YouTube youtube)) return;
        begin();
        try {
            result.setUrl(youtube.fetch(result));
        } finally {
            end();
        }
    }

    private synchronized void begin() {
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        sequence++;
        active++;
        notifyAll();
    }

    private synchronized void end() {
        active--;
        notifyAll();
    }

    private synchronized long beginPlayback() {
        begin();
        return ++playbackSequence;
    }

    private synchronized void completePlayback(long current, Extractor extractor, Result result) {
        if (current != playbackSequence || Thread.currentThread().isInterrupted()) throw new CancellationException();
        if (extractor != thunder && result.getResolvedEpisodes().isEmpty()) thunder.stop();
    }

    private void addCallable(Iterator<Episode> iterator, List<Callable<List<Episode>>> items) {
        String url = iterator.next().getUrl();
        String scheme = UriUtil.scheme(url);
        if ("push".equals(scheme) || "video".equals(scheme) || "webview".equals(scheme)) return;
        if (Thunder.Parser.match(url) && !Thunder.Parser.isDeferred(url)) {
            items.add(Thunder.Parser.get(url));
            iterator.remove();
        } else if (YouTube.Parser.match(url)) {
            items.add(YouTube.Parser.get(url));
            iterator.remove();
        }
    }

    public void parse(Vod vod) throws Exception {
        begin();
        try (ExecutorService executor = Executors.newCachedThreadPool()) {
            ExecutionException missing = null;
            for (Flag flag : vod.getFlags()) {
                ExecutionException failure = parseEpisodes(flag, executor);
                if (missing == null) missing = failure;
            }
            if (missing != null && Flag.firstWithEpisodes(vod.getFlags()) == null) throw missing;
        } finally {
            end();
        }
    }

    private ExecutionException parseEpisodes(Flag flag, ExecutorService executor) throws InterruptedException, ExecutionException {
        List<Callable<List<Episode>>> items = new ArrayList<>();
        Iterator<Episode> iterator = flag.getEpisodes().iterator();
        while (iterator.hasNext()) addCallable(iterator, items);
        List<Future<List<Episode>>> results = executor.invokeAll(items, 30, TimeUnit.SECONDS);
        ExecutionException missing = null;
        for (int i = 0; i < results.size(); i++) {
            try {
                flag.getEpisodes().addAll(results.get(i).get());
            } catch (ExecutionException e) {
                if (!isMissingNewPipe(items.get(i), e)) throw e;
                flag.markMissingNewPipe();
                if (missing == null) missing = e;
            }
        }
        return missing;
    }

    private boolean isMissingNewPipe(Callable<List<Episode>> parser, ExecutionException error) {
        return parser instanceof YouTube.Parser && error.getCause() instanceof RuntimeModule.MissingException missing && missing.module == RuntimeModule.NEWPIPE;
    }

    public String fetch(Result result) throws Exception {
        String url = fetch(result, result.getUrl().v());
        if (result.getResolvedEpisodes().isEmpty()) return url;
        result.setUrl(url);
        Episode selected = result.getResolvedEpisodes().stream().filter(Episode::isSelected).findFirst().orElseThrow();
        return fetch(result, selected.getUrl());
    }

    public String fetch(Result result, String id) throws Exception {
        long current = beginPlayback();
        try {
            id = resolveEpisode(result, id);
            Uri uri = TorrentUrl.match(id) ? UriUtil.uri(id) : result.getUrl().uri();
            String url = result.getUrl().v();
            Extractor extractor = getExtractor(uri);
            if (extractor != null) result.setParse(extractor instanceof Video ? 1 : 0);
            url = extractor == null ? url : extractor.fetch(result, id);
            validateEpisode(result, id);
            BaseLoader.get().requireProxy(url);
            completePlayback(current, extractor, result);
            return url;
        } finally {
            end();
        }
    }

    private String resolveEpisode(Result result, String id) {
        if (!SourceUrl.match(id) || result.getResolvedEpisodes().isEmpty()) return id;
        Episode selected = result.getResolvedEpisodes().stream().filter(episode -> SourceUrl.same(episode.getUrl(), id)).findFirst().orElseThrow(() -> new IllegalArgumentException("Source episode is no longer available"));
        String target = SourceUrl.from(selected.getUrl()).target();
        result.setResolvedEpisodes(List.of());
        result.setUrl(target);
        return target;
    }

    private void validateEpisode(Result result, String id) {
        if (SourceUrl.match(id) && result.getResolvedEpisodes().stream().noneMatch(episode -> SourceUrl.same(episode.getUrl(), id))) throw new IllegalArgumentException("Source episode is no longer available");
    }

    public synchronized void prepareVodPlayback() {
        playbackSequence++;
        for (Extractor extractor : extractors) {
            if (extractor == thunder) thunder.cancelPending();
            else extractor.stop();
        }
    }

    public synchronized void stop() {
        playbackSequence++;
        extractors.forEach(Extractor::stop);
    }

    public synchronized void exit() {
        long current = sequence;
        Task.execute(() -> exit(current));
    }

    private synchronized void exit(long current) {
        try {
            while (current == sequence && active > 0) wait();
            if (current == sequence) extractors.forEach(Extractor::exit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public interface Extractor {

        default String fetch(Result result, String id) throws Exception {
            return fetch(result);
        }

        default String fetch(Result result) throws Exception {
            return fetch(result.getUrl().v());
        }

        String fetch(String url) throws Exception;

        boolean match(Uri uri);

        default void stop() {}

        default void exit() {}
    }

    private static class Loader {
        static volatile Source INSTANCE = new Source();
    }
}
