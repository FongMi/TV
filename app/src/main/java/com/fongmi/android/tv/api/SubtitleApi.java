package com.fongmi.android.tv.api;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.impl.ApiCallback;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.github.catvod.net.Download;
import com.github.catvod.net.NetOptions;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Task;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class SubtitleApi {

    private static final int LOOKUP_TIMEOUT = 8;
    private static final int AUTH_DOWNLOAD_TIMEOUT = 20;
    private static final NetOptions NO_REDIRECT = NetOptions.from("{\"redirect\":0}");
    private static final AtomicInteger NEXT_TAG = new AtomicInteger();

    private final String tag = SubtitleApi.class.getSimpleName() + NEXT_TAG.incrementAndGet();
    private final AtomicInteger requestId = new AtomicInteger();
    private Download download;

    public void cancel() {
        requestId.incrementAndGet();
        OkHttp.cancel(tag);
        cancelDownload();
    }

    public void search(List<Option> options, SubtitleQuery query, Map<Service, Integer> offsets, Consumer<SearchResult> result) {
        int id = begin();
        List<Option> sources = options.stream().filter(option -> offsets.isEmpty() || offsets.containsKey(option.service())).toList();
        if (sources.isEmpty()) {
            result.accept(new SearchResult(List.of(), Map.of(), List.of()));
            return;
        }
        boolean preferChinese = offsets.isEmpty() && Locale.getDefault().getLanguage().equals("zh") && sources.stream().anyMatch(option -> option.service() == Service.SUBTITLEDB);
        SearchBatch batch = new SearchBatch(sources, preferChinese, result);
        for (Option option : sources) searchSource(id, option, query, offsets.getOrDefault(option.service(), 0), batch);
        if (preferChinese) enqueue(id, SubtitleServiceSource.subtitleDbSearch(query, 0, "zh,zt,zc,za"), batch::onPreferredPage, e -> batch.onPreferredError());
    }

    private void searchSource(int id, Option option, SubtitleQuery query, int pos, SearchBatch batch) {
        Service service = option.service();
        Consumer<SubtitleSearchPage> success = page -> batch.onPage(service, page);
        Consumer<Exception> error = e -> batch.onError(service);
        switch (service) {
            case ASSRT -> enqueueAssrt(id, AssrtSource.search(option, query.title(), pos), AssrtMirrorSource.search(query.title(), pos), success, error);
            case SHOOTER -> enqueue(id, SubtitleServiceSource.shooterSearch(query.title()), success, error);
            case XUNLEI -> enqueue(id, SubtitleServiceSource.xunleiSearch(query), success, error);
            case SUBDL -> enqueue(id, SubtitleServiceSource.subdlSearch(option, query), success, error);
            case SUBTITLEDB -> enqueue(id, SubtitleServiceSource.subtitleDbSearch(query, pos, ""), success, error);
            case GESTDOWN -> lookupTitle(id, SubtitleServiceSource.gestdownLookup(query), success, error);
            case SUBTIS -> lookupTitle(id, SubtitleServiceSource.subtisLookup(query.title()), success, error);
            case OPENSUBTITLES -> enqueue(id, SubtitleServiceSource.openSubtitlesSearch(option, query), success, error);
            case SUBSOURCE -> lookupTitle(id, SubtitleServiceSource.subSourceLookup(option, query), success, error);
        }
    }

    private void lookupTitle(int id, SubtitleRequest<SubtitleRequest<SubtitleSearchPage>> lookup, Consumer<SubtitleSearchPage> success, Consumer<Exception> error) {
        if (lookup == null) success.accept(SubtitleSearchPage.empty());
        else enqueue(id, lookup, request -> searchTitle(id, request, success, error), error);
    }

    private void searchTitle(int id, SubtitleRequest<SubtitleSearchPage> request, Consumer<SubtitleSearchPage> success, Consumer<Exception> error) {
        if (request == null) success.accept(SubtitleSearchPage.empty());
        else enqueue(id, request, success, error);
    }

    private <T> void enqueue(int id, SubtitleRequest<T> request, Consumer<T> success, Consumer<Exception> error) {
        newStrictCall(request.request(), LOOKUP_TIMEOUT).enqueue(new ApiCallback<>(id, requestId, request.parser(), success, error));
    }

    public void detail(Option option, int subtitleId, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        int id = begin();
        enqueueAssrt(id, AssrtSource.detail(option, subtitleId), AssrtMirrorSource.detail(subtitleId), success, error);
    }

    private <T> void enqueueAssrt(int id, SubtitleRequest<T> request, List<SubtitleRequest<T>> mirrors, Consumer<T> success, Consumer<Exception> error) {
        if (mirrors.isEmpty()) {
            enqueue(id, request, success, error);
            return;
        }
        ApiCallback<T> callback = new ApiCallback<>(id, requestId, request.parser(), success, error);
        Runnable next = () -> ApiCallback.post(id, requestId, () -> enqueueAssrt(id, mirrors.get(0), mirrors.subList(1, mirrors.size()), success, error));
        newStrictCall(request.request(), LOOKUP_TIMEOUT).enqueue(new AssrtFallback(callback, next));
    }

    private record AssrtFallback(Callback callback, Runnable next) implements Callback {

        @Override
        public void onFailure(@NonNull Call call, @NonNull IOException e) {
            next.run();
        }

        @Override
        public void onResponse(@NonNull Call call, @NonNull Response response) throws IOException {
            if (response.code() >= 500 && response.code() < 600) {
                response.close();
                next.run();
            } else {
                callback.onResponse(call, response);
            }
        }
    }

    public void loadSubtitle(Option option, SubtitleSearchItem item, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        int id = begin();
        resolveFile(id, option, item, file -> downloadFile(id, option, file, success, error), error);
    }

    private void resolveFile(int id, Option option, SubtitleSearchItem item, Consumer<SubtitleSearchItem> success, Consumer<Exception> error) {
        if (item.getService() == Service.OPENSUBTITLES && !item.hasUrl()) enqueue(id, SubtitleServiceSource.resolveOpenSubtitles(option, item), success, error);
        else success.accept(item);
    }

    private static Request downloadRequest(Option option, SubtitleSearchItem item) {
        if (needsDownloadKey(item)) return SubtitleServiceSource.subSourceDownload(option, item.getUrl());
        return new Request.Builder().url(item.getUrl()).build();
    }

    private static boolean needsDownloadKey(SubtitleSearchItem item) {
        return item.getService() == Service.SUBSOURCE;
    }

    private void downloadFile(int id, Option option, SubtitleSearchItem item, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        Download task = SubtitleArchive.createDownload(item.getName(), downloadRequest(option, item)).tag(tag);
        download = task;
        SubtitleDownloadCallback callback = new SubtitleDownloadCallback(this, task, id, item, success, error);
        if (needsDownloadKey(item)) task.resume(false).start(request -> newStrictCall(request, AUTH_DOWNLOAD_TIMEOUT), callback);
        else task.start(callback);
    }

    private void cancelDownload() {
        Download task = download;
        download = null;
        if (task != null) task.cancel();
    }

    private int begin() {
        cancel();
        return requestId.get();
    }

    private Call newStrictCall(Request request, int timeout) {
        OkHttpClient strict = Strict.CLIENT;
        OkHttpClient client = OkHttp.client().newBuilder().followSslRedirects(false)
                .sslSocketFactory(strict.sslSocketFactory(), strict.x509TrustManager())
                .hostnameVerifier(strict.hostnameVerifier()).build();
        Request tagged = request.newBuilder().tag(NetOptions.class, NO_REDIRECT).tag(tag).build();
        Call call = client.newCall(tagged);
        call.timeout().timeout(timeout, TimeUnit.SECONDS);
        return call;
    }

    private void unzip(int id, SubtitleSearchItem item, File file, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        if (id != requestId.get()) return;
        try {
            List<File> files = SubtitleArchive.unzip(file, item.getUrl(), () -> id != requestId.get());
            List<SubtitleSearchItem> items = SubtitleSearchItem.fromFiles(files, item.getLang());
            ApiCallback.post(id, requestId, () -> success.accept(items));
        } catch (IOException | UncheckedIOException e) {
            ApiCallback.post(id, requestId, () -> error.accept(e));
        }
    }

    private boolean clearDownload(Download task) {
        if (download != task) return false;
        download = null;
        return true;
    }

    private void completeDownload(int id, SubtitleSearchItem item, File file, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        if (item.isZip()) Task.execute(() -> unzip(id, item, file, success, error));
        else success.accept(List.of(SubtitleSearchItem.from(item.getId(), item.getName(), file.getAbsolutePath(), item.getLang())));
    }

    private record SubtitleDownloadCallback(SubtitleApi api, Download task, int id, SubtitleSearchItem item, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) implements Download.Callback {

        @Override
        public void error(String msg) {
            ApiCallback.post(id, api.requestId, () -> {
                if (api.clearDownload(task)) error.accept(new IOException(msg));
            });
        }

        @Override
        public void success(File file) {
            ApiCallback.post(id, api.requestId, () -> {
                if (api.clearDownload(task)) api.completeDownload(id, item, file, success, error);
            });
        }
    }

    public record SearchResult(List<SubtitleSearchItem> items, Map<Service, Integer> offsets, List<Service> failedSources) {
    }

    static final class SearchBatch {

        private final List<Option> options;
        private final Consumer<SearchResult> result;
        private final EnumMap<Service, SubtitleSearchPage> pages = new EnumMap<>(Service.class);
        private final Set<Service> failures = EnumSet.noneOf(Service.class);

        private int pending;
        private List<SubtitleSearchItem> preferred = List.of();

        SearchBatch(List<Option> options, boolean preferChinese, Consumer<SearchResult> result) {
            this.options = options;
            this.result = result;
            this.pending = options.size() + (preferChinese ? 1 : 0);
        }

        void onPage(Service service, SubtitleSearchPage page) {
            pages.put(service, page);
            complete();
        }

        void onPreferredPage(SubtitleSearchPage page) {
            preferred = page.getItems();
            complete();
        }

        void onPreferredError() {
            complete();
        }

        void onError(Service service) {
            failures.add(service);
            complete();
        }

        private void complete() {
            if (--pending == 0) result.accept(mergePages());
        }

        private SearchResult mergePages() {
            List<SubtitleSearchItem> items = new ArrayList<>();
            Map<Service, Integer> offsets = new EnumMap<>(Service.class);
            for (Option option : options) mergePage(option.service(), items, offsets);
            return new SearchResult(items, Map.copyOf(offsets), List.copyOf(failures));
        }

        private void mergePage(Service service, List<SubtitleSearchItem> items, Map<Service, Integer> offsets) {
            SubtitleSearchPage page = pages.get(service);
            if (service == Service.SUBTITLEDB) items.addAll(mergeSubtitleDb(page));
            else if (page != null) items.addAll(page.getItems());
            if (page != null && page.getNextOffset() > 0) offsets.put(service, page.getNextOffset());
        }

        private List<SubtitleSearchItem> mergeSubtitleDb(SubtitleSearchPage page) {
            if (page == null) return preferred;
            if (preferred.isEmpty()) return page.getItems();
            List<SubtitleSearchItem> items = new ArrayList<>(preferred);
            Set<String> urls = new HashSet<>();
            preferred.forEach(item -> urls.add(item.getUrl()));
            for (SubtitleSearchItem item : page.getItems()) if (urls.add(item.getUrl())) items.add(item);
            return items;
        }
    }

    private static final class Strict {
        private static final OkHttpClient CLIENT = new OkHttpClient();
    }
}
