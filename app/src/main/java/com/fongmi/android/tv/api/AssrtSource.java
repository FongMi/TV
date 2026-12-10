package com.fongmi.android.tv.api;

import android.text.TextUtils;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.AssrtResponse;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.impl.ApiCallback;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Trans;
import com.google.common.primitives.Ints;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

final class AssrtSource {

    private static final int PAGE_SIZE = 15;
    private static final int ERROR_BODY_LIMIT = 8192;
    private static final String BACKUP_HOST = "api.makedie.me";
    private static final Pattern HTML_DOCUMENT = Pattern.compile("\\s*<(?:!doctype\\s+html|html)(?=[\\s>])", Pattern.CASE_INSENSITIVE);

    private static final HttpUrl SEARCH = HttpUrl.get("https://api.assrt.net/v1/sub/search");
    private static final HttpUrl DETAIL = HttpUrl.get("https://api.assrt.net/v1/sub/detail");

    static List<SubtitleRequest<SubtitleSearchPage>> search(Option option, String keyword, int pos) {
        HttpUrl url = SEARCH.newBuilder().addQueryParameter("q", Trans.t2s(false, keyword))
                .addQueryParameter("cnt", String.valueOf(PAGE_SIZE)).addQueryParameter("pos", String.valueOf(pos)).addQueryParameter("filelist", "1").build();
        return requests(option, url, response -> parseSearch(response, pos));
    }

    static List<SubtitleRequest<List<SubtitleSearchItem>>> detail(Option option, int subtitleId) {
        HttpUrl url = DETAIL.newBuilder().addQueryParameter("id", String.valueOf(subtitleId)).build();
        return requests(option, url, response -> parseDetail(response, subtitleId));
    }

    private static <T> List<SubtitleRequest<T>> requests(Option option, HttpUrl url, ApiCallback.Parser<T> parser) {
        if (!hasCredentials(option)) return List.of();
        Request primary = new Request.Builder().url(url).header("Authorization", "Bearer " + option.token()).build();
        Request backup = primary.newBuilder().url(url.newBuilder().host(BACKUP_HOST).build()).build();
        return List.of(new SubtitleRequest<>(primary, parser), new SubtitleRequest<>(backup, parser));
    }

    static boolean hasCredentials(Option option) {
        return option != null && option.service() == Service.ASSRT && option.isReady() && !option.token().trim().isEmpty();
    }

    static void checkResponse(HttpUrl source, Response response) throws IOException {
        int code = response.code();
        if (code == 200) return;
        IOException error = isApi(source) ? apiHttpError(response, code) : SubtitleRequest.httpError(response);
        if (code >= 500 && code < 600 && !(error instanceof ApiError)) throw new UnavailableException(error);
        throw error;
    }

    private static boolean isApi(HttpUrl url) {
        return SEARCH.host().equals(url.host()) || BACKUP_HOST.equals(url.host());
    }

    private static IOException apiHttpError(Response response, int code) {
        IOException error = SubtitleRequest.httpError(response);
        if (code == 401 || code == 429 || code < 400 || code >= 600) return error;
        try {
            Integer status = apiStatus(readObject(response.peekBody(ERROR_BODY_LIMIT).string()));
            if (status != null && status != 0) return new ApiError(status, error.getMessage());
        } catch (IOException e) {
            error.initCause(e);
        }
        return error;
    }

    static boolean allowsMirror(Exception error) {
        return error instanceof UnavailableException || (error instanceof ApiError apiError && apiError.isTemporary());
    }

    static String readBody(Response response) throws IOException {
        String text;
        try {
            text = response.body().string();
        } catch (IOException e) {
            throw new UnavailableException(e);
        }
        if (text.isEmpty()) throw new IOException(ResUtil.getString(R.string.error_empty));
        return text;
    }

    private static SubtitleSearchPage parseSearch(Response response, int pos) throws IOException {
        JsonObject root = readResult(response);
        JsonElement rows = subtitleRows(root);
        int count = rows.isJsonArray() ? rows.getAsJsonArray().size() : 0;
        List<SubtitleSearchItem> items = AssrtResponse.from(root).getSubtitles().stream().map(AssrtSource::searchItem).filter(Objects::nonNull).toList();
        return SubtitleSearchPage.from(items, count >= PAGE_SIZE ? pos + count : 0);
    }

    private static List<SubtitleSearchItem> parseDetail(Response response, int subtitleId) throws IOException {
        return AssrtResponse.from(readResult(response)).getSubtitles().stream().filter(subtitle -> subtitle.getId() == subtitleId)
                .flatMap(subtitle -> detailItems(subtitle).stream()).toList();
    }

    private static JsonObject readResult(Response response) throws IOException {
        String body = readBody(response);
        JsonObject root = readObject(body);
        if (root == null && isHtmlDocument(body)) throw new UnavailableException(new IOException("Unexpected HTML from ASSRT API"));
        Integer status = apiStatus(root);
        if (status != null && status != 0) throw new ApiError(status, apiMessage(root, status));
        JsonElement rows = status == null ? null : subtitleRows(root);
        if (rows == null || (!rows.isJsonArray() && !rows.isJsonObject())) throw new IOException("Invalid ASSRT response");
        return root;
    }

    static boolean isHtmlDocument(String text) {
        return HTML_DOCUMENT.matcher(text).lookingAt();
    }

    private static JsonObject readObject(String text) {
        try {
            JsonElement value = JsonParser.parseString(text);
            return value.isJsonObject() ? value.getAsJsonObject() : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    private static Integer apiStatus(JsonObject root) {
        return root == null ? null : Ints.tryParse(Json.safeString(root, "status"));
    }

    private static String apiMessage(JsonObject root, int status) {
        return first(Json.safeString(root, "errmsg"), Json.safeString(root, "message"), String.valueOf(status));
    }

    private static JsonElement subtitleRows(JsonObject root) {
        JsonElement sub = root.get("sub");
        return sub == null || !sub.isJsonObject() ? null : sub.getAsJsonObject().get("subs");
    }

    private static SubtitleSearchItem searchItem(AssrtResponse.Subtitle subtitle) {
        int id = subtitle.getId();
        if (id <= 0 || !hasSearchFiles(subtitle)) return null;
        String name = first(subtitle.getNativeName(), subtitle.getTitle(), subtitle.getFileName(), subtitle.getVideoName());
        return SubtitleSearchItem.result(Service.ASSRT, id, name, "", subtitle.getLanguage());
    }

    private static List<SubtitleSearchItem> detailItems(AssrtResponse.Subtitle subtitle) {
        List<SubtitleSearchItem> items = new ArrayList<>();
        String name = first(subtitle.getFileName(), subtitle.getNativeName(), subtitle.getTitle(), subtitle.getVideoName());
        for (AssrtResponse.SubtitleFile file : subtitle.getFiles()) addDetailFile(items, subtitle, file, name);
        String url = subtitle.getUrl();
        if (items.isEmpty() || SubtitleArchive.isZip(name, url)) addDetailItem(items, subtitle, name, url);
        return items;
    }

    private static void addDetailFile(List<SubtitleSearchItem> items, AssrtResponse.Subtitle subtitle, AssrtResponse.SubtitleFile file, String fallbackName) {
        if (TextUtils.isEmpty(file.getUrl())) return;
        addDetailItem(items, subtitle, first(file.getName(), fallbackName), file.getUrl());
    }

    private static void addDetailItem(List<SubtitleSearchItem> items, AssrtResponse.Subtitle subtitle, String name, String url) {
        HttpUrl download = AssrtDownloadSource.downloadUrl(HttpUrl.parse(url));
        if (download == null || AssrtDownloadSource.subtitleId(download) != subtitle.getId() || !SubtitleArchive.isSupported(name, url)) return;
        items.add(SubtitleSearchItem.result(Service.ASSRT, subtitle.getId(), name, url, subtitle.getLanguage()));
    }

    private static boolean hasSearchFiles(AssrtResponse.Subtitle subtitle) {
        return !subtitle.hasFileList() || subtitle.getFiles().stream().anyMatch(file -> SubtitleArchive.isSupported(file.getName(), ""));
    }

    private static String first(String... values) {
        for (String value : values) if (!TextUtils.isEmpty(value)) return value;
        return "";
    }

    static final class UnavailableException extends IOException {

        UnavailableException(IOException cause) {
            super(cause.getMessage(), cause);
        }
    }

    private static final class ApiError extends IOException {

        private final int status;

        ApiError(int status, String message) {
            super(message);
            this.status = status;
        }

        boolean isTemporary() {
            return status == 30000 || status == 30001 || status == 30002 || status == 30300;
        }
    }
}
