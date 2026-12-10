package com.fongmi.android.tv.api;

import androidx.annotation.NonNull;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.impl.ApiCallback;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.ResUtil;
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
import java.util.function.Supplier;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class SubtitleApi {

    private static final int LOOKUP_TIMEOUT = 8;
    private static final int DOWNLOAD_TIMEOUT = 20;
    private static final NetOptions NO_REDIRECT = NetOptions.from("{\"redirect\":0}");
    private static final AtomicInteger NEXT_TAG = new AtomicInteger();

    private final String tag = SubtitleApi.class.getSimpleName() + NEXT_TAG.incrementAndGet();
    private final AtomicInteger requestId = new AtomicInteger();
    private final Supplier<OkHttpClient> clients;
    private Download download;

    public SubtitleApi() {
        this(OkHttp::client);
    }

    SubtitleApi(Supplier<OkHttpClient> clients) {
        this.clients = clients;
    }

    public void cancel() {
        requestId.incrementAndGet();
        OkHttp.cancel(clients.get(), tag);
        cancelDownload();
    }

    public void search(List<Option> options, SubtitleQuery query, Map<Service, Integer> offsets, Consumer<SearchResult> result) {
        int id = begin();
        List<Option> sources = options.stream().filter(option -> option.service() != Service.ASSRT || AssrtSource.hasCredentials(option))
                .filter(option -> offsets.isEmpty() || offsets.containsKey(option.service())).toList();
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
            case ASSRT -> lookupAssrt(id, AssrtSource.search(option, query.title(), pos), AssrtMirrorSource.search(query.title(), pos), success, error);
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
        lookupAssrt(id, AssrtSource.detail(option, subtitleId), AssrtMirrorSource.detail(subtitleId), files -> {
            if (files.isEmpty()) error.accept(new IOException(ResUtil.getString(R.string.error_empty)));
            else success.accept(files);
        }, error);
    }

    private <T> void lookupAssrt(int id, List<SubtitleRequest<T>> api, List<SubtitleRequest<T>> websites, Consumer<T> success, Consumer<Exception> error) {
        if (api.isEmpty()) {
            error.accept(new IOException("ASSRT API credentials unavailable"));
            return;
        }
        List<SubtitleRequest<T>> requests = new ArrayList<>(api);
        requests.addAll(websites);
        enqueueAssrt(id, requests, success, error);
    }

    private <T> void enqueueAssrt(int id, List<SubtitleRequest<T>> requests, Consumer<T> success, Consumer<Exception> error) {
        if (id != requestId.get()) return;
        SubtitleRequest<T> request = requests.get(0);
        Runnable next = requests.size() == 1 ? null : () -> enqueueAssrt(id, requests.subList(1, requests.size()), success, error);
        newSubtitleCall(clients.get(), request.request(), LOOKUP_TIMEOUT).enqueue(new AssrtFallback<>(id, requestId, request.parser(), success, error, next));
    }

    private record AssrtFallback<T>(int id, AtomicInteger currentId, ApiCallback.Parser<T> parser, Consumer<T> success, Consumer<Exception> error, Runnable next) implements Callback {

        @Override
        public void onFailure(@NonNull Call call, @NonNull IOException e) {
            fail(new AssrtSource.UnavailableException(e));
        }

        @Override
        public void onResponse(@NonNull Call call, @NonNull Response response) {
            T result;
            try (response) {
                if (id != currentId.get()) return;
                AssrtSource.checkResponse(call.request().url(), response);
                result = parser.parse(response);
            } catch (Exception e) {
                fail(e);
                return;
            }
            ApiCallback.post(id, currentId, () -> success.accept(result));
        }

        private void fail(Exception e) {
            ApiCallback.post(id, currentId, () -> {
                if (next != null && AssrtSource.allowsMirror(e)) next.run();
                else error.accept(e);
            });
        }
    }

    public void loadSubtitle(Option option, SubtitleSearchItem item, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        int id = begin();
        if (item.getService() == Service.ASSRT) downloadAssrt(id, option, item, success, error);
        else resolveFile(id, option, item, file -> downloadFile(id, option, file, success, error), error);
    }

    private void downloadAssrt(int id, Option option, SubtitleSearchItem item, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        if (!AssrtSource.hasCredentials(option)) {
            error.accept(new IOException("ASSRT API credentials unavailable"));
            return;
        }
        HttpUrl url = AssrtDownloadSource.fileUrl(item);
        if (url == null) {
            error.accept(new IOException("Invalid ASSRT download URL"));
            return;
        }
        downloadAssrtFile(id, item, url, success, e -> downloadAssrtFallback(id, option, item, url, success, error));
    }

    private void downloadAssrtFallback(int id, Option option, SubtitleSearchItem item, HttpUrl url, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        if (AssrtDownloadSource.isWebsite(url)) downloadAssrtFromApi(id, option, item, url, success, error);
        else if (AssrtDownloadSource.isPackage(url)) downloadAssrtFromWebsites(id, item, AssrtDownloadSource.websites(url), success, error);
        else downloadAssrtMember(id, option, url, success, error);
    }

    private void downloadAssrtFromApi(int id, Option option, SubtitleSearchItem item, HttpUrl url, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        Runnable useWebsites = () -> downloadAssrtFromWebsites(id, item, AssrtDownloadSource.websites(url), success, error);
        lookupAssrtFiles(id, option, url, files -> downloadMatchingAssrtPackage(id, item, url, files, success, useWebsites), e -> {
            if (AssrtSource.allowsMirror(e)) useWebsites.run();
            else error.accept(e);
        });
    }

    private void downloadMatchingAssrtPackage(int id, SubtitleSearchItem item, HttpUrl url, List<SubtitleSearchItem> files, Consumer<List<SubtitleSearchItem>> success, Runnable useWebsites) {
        SubtitleSearchItem file = files.stream().filter(candidate -> AssrtDownloadSource.matchesPackage(candidate, url)).findFirst().orElse(null);
        if (file == null) useWebsites.run();
        else downloadAssrtFile(id, item, AssrtDownloadSource.fileUrl(file), success, e -> useWebsites.run());
    }

    private void downloadAssrtMember(int id, Option option, HttpUrl url, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        lookupAssrtFiles(id, option, url, files -> downloadAssrtArchive(id, url, files, success, error), error);
    }

    private void downloadAssrtArchive(int id, HttpUrl url, List<SubtitleSearchItem> files, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        SubtitleSearchItem archive = files.stream().filter(AssrtDownloadSource::isZipPackage).findFirst().orElse(null);
        if (archive == null) {
            error.accept(new IOException("ASSRT subtitle file unavailable"));
            return;
        }
        List<HttpUrl> urls = AssrtDownloadSource.websites(AssrtDownloadSource.fileUrl(archive));
        downloadAssrtFromWebsites(id, archive, urls, entries -> selectAssrtMember(url, entries, success, error), error);
    }

    private void lookupAssrtFiles(int id, Option option, HttpUrl url, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        lookupAssrt(id, AssrtSource.detail(option, AssrtDownloadSource.subtitleId(url)), List.of(), success, error);
    }

    private void selectAssrtMember(HttpUrl url, List<SubtitleSearchItem> files, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        String name = AssrtDownloadSource.filename(url);
        List<SubtitleSearchItem> matches = files.stream().filter(file -> name.equals(file.getName())).toList();
        if (matches.size() == 1) success.accept(matches);
        else error.accept(new IOException("ASSRT subtitle file unavailable"));
    }

    private void downloadAssrtFromWebsites(int id, SubtitleSearchItem item, List<HttpUrl> urls, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        downloadAssrtFile(id, item, urls.get(0), success, e -> {
            if (urls.size() == 1) error.accept(e);
            else downloadAssrtFromWebsites(id, item, urls.subList(1, urls.size()), success, error);
        });
    }

    private void downloadAssrtFile(int id, SubtitleSearchItem item, HttpUrl url, Consumer<List<SubtitleSearchItem>> success, Consumer<Exception> error) {
        Request request = new Request.Builder().url(url).build();
        Download task = SubtitleArchive.createDownload(item.getName(), request).tag(tag).resume(false);
        startDownload(id, task, req -> newAssrtDownloadCall(req, new AssrtDownloadSource(item.isZip())), file -> completeDownload(id, item, file, items -> {
            if (items.isEmpty()) error.accept(new IOException("ASSRT subtitle file unavailable"));
            else success.accept(items);
        }, error), error);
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
        Call.Factory factory = null;
        if (needsDownloadKey(item)) {
            task.resume(false);
            factory = request -> newStrictCall(request, DOWNLOAD_TIMEOUT);
        }
        startDownload(id, task, factory, file -> completeDownload(id, item, file, success, error), error);
    }

    private void startDownload(int id, Download task, Call.Factory factory, Consumer<File> success, Consumer<Exception> error) {
        if (id != requestId.get()) return;
        download = task;
        task.start(factory, new SubtitleDownloadCallback(this, task, id, success, error));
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
        OkHttpClient client = clients.get().newBuilder().followRedirects(false).followSslRedirects(false)
                .sslSocketFactory(strict.sslSocketFactory(), strict.x509TrustManager())
                .hostnameVerifier(strict.hostnameVerifier()).build();
        return newSubtitleCall(client, request, timeout);
    }

    private Call newAssrtDownloadCall(Request request, Interceptor interceptor) {
        OkHttpClient.Builder builder = clients.get().newBuilder();
        builder.interceptors().add(0, interceptor);
        return newSubtitleCall(builder.build(), request, DOWNLOAD_TIMEOUT);
    }

    private Call newSubtitleCall(OkHttpClient client, Request request, int timeout) {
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

    private record SubtitleDownloadCallback(SubtitleApi api, Download task, int id, Consumer<File> success, Consumer<Exception> error) implements Download.Callback {

        @Override
        public void error(String msg) {
            ApiCallback.post(id, api.requestId, () -> {
                if (api.clearDownload(task)) error.accept(new IOException(msg));
            });
        }

        @Override
        public void success(File file) {
            ApiCallback.post(id, api.requestId, () -> {
                if (api.clearDownload(task)) success.accept(file);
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
