package com.fongmi.android.tv.api;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Trans;
import com.google.common.primitives.Ints;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.StringJoiner;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

final class SubtitleServiceSource {

    private static final String SHOOTER_URL = "https://www.shooter.cn/api/subapi.php";
    private static final HttpUrl XUNLEI_URL = HttpUrl.get("https://api-shoulei-ssl.xunlei.com/oracle/subtitle");
    private static final HttpUrl XUNLEI_DOWNLOAD = HttpUrl.get("https://subtitle.v.geilijiasu.com/");
    private static final HttpUrl SUBDL_URL = HttpUrl.get("https://api.subdl.com/api/v1/subtitles");
    private static final HttpUrl SUBDL_DOWNLOAD = HttpUrl.get("https://dl.subdl.com/");
    private static final HttpUrl SUBTITLE_DB = HttpUrl.get("https://api.thesubtitledb.org/");
    private static final HttpUrl GESTDOWN = HttpUrl.get("https://api.gestdown.info/");
    private static final HttpUrl SUBTIS = HttpUrl.get("https://api.subt.is/v1/");
    private static final HttpUrl OPEN_SUBTITLES = HttpUrl.get("https://api.opensubtitles.com/api/v1/");
    private static final HttpUrl SUB_SOURCE = HttpUrl.get("https://api.subsource.net/api/v1/");
    private static final String LIMIT = "30";
    private static final Pattern TITLE_YEAR = Pattern.compile(" \\([0-9]{4}\\)$");

    static SubtitleRequest<SubtitleSearchPage> shooterSearch(String keyword) {
        FormBody body = new FormBody.Builder().add("format", "json").add("lang", "Chn").add("pathinfo", Trans.t2s(false, keyword)).build();
        Request request = new Request.Builder().url(SHOOTER_URL).post(body).build();
        return new SubtitleRequest<>(request, response -> readShooter(response, keyword));
    }

    private static SubtitleSearchPage readShooter(Response response, String keyword) throws IOException {
        SubtitleRequest.checkResponse(response);
        byte[] data = response.body().bytes();
        if (data.length == 1 && data[0] == (byte) 0xff) return SubtitleSearchPage.empty();
        JsonElement root = JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
        if (!root.isJsonArray()) throw new IOException("Invalid Shooter response");
        List<SubtitleSearchItem> items = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray()) if (element.isJsonObject()) addShooterFiles(items, element.getAsJsonObject(), keyword);
        return SubtitleSearchPage.from(items, 0);
    }

    private static void addShooterFiles(List<SubtitleSearchItem> items, JsonObject subtitle, String keyword) {
        String description = Json.safeString(subtitle, "Desc");
        for (JsonElement element : array(subtitle, "Files")) if (element.isJsonObject()) addShooterFile(items, element.getAsJsonObject(), description, keyword);
    }

    private static void addShooterFile(List<SubtitleSearchItem> items, JsonObject file, String description, String keyword) {
        HttpUrl url = HttpUrl.parse(Json.safeString(file, "Link"));
        if (url == null || !url.isHttps()) return;
        String extension = Json.safeString(file, "Ext");
        String title = description.isEmpty() ? keyword + " " + (items.size() + 1) : description;
        String name = title + "." + extension;
        if (SubtitleArchive.isSupported(name, "")) items.add(SubtitleSearchItem.result(Service.SHOOTER, 0, name, url.toString(), "zh"));
    }

    static SubtitleRequest<SubtitleSearchPage> xunleiSearch(SubtitleQuery query) {
        String keyword = xunleiKeyword(query);
        Request request = get(XUNLEI_URL.newBuilder().addQueryParameter("name", keyword));
        return new SubtitleRequest<>(request, response -> readXunlei(response, keyword));
    }

    private static String xunleiKeyword(SubtitleQuery query) {
        String title = Trans.t2s(false, query.title());
        if (!query.isEpisode()) return title;
        int season = Integer.parseInt(query.season());
        int episode = Integer.parseInt(query.episode());
        return String.format(Locale.ROOT, "%s S%02dE%02d", title, season, episode);
    }

    private static SubtitleSearchPage readXunlei(Response response, String keyword) throws IOException {
        JsonObject root = readObject(response, Service.XUNLEI);
        JsonElement data = root.get("data");
        if (!"0".equals(Json.safeString(root, "code")) || data == null || !data.isJsonArray()) throw new IOException("Invalid Xunlei response");
        return mapPage(data.getAsJsonArray(), row -> xunleiItem(keyword, row));
    }

    private static SubtitleSearchItem xunleiItem(String keyword, JsonObject row) {
        String name = filename(first(row, "name", keyword), Json.safeString(row, "ext"));
        HttpUrl url = link(XUNLEI_DOWNLOAD, Json.safeString(row, "url"), "/");
        return direct(Service.XUNLEI, name, url, xunleiLanguages(array(row, "languages")));
    }

    private static String xunleiLanguages(JsonArray values) {
        StringJoiner languages = new StringJoiner(" / ");
        for (JsonElement value : values) {
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) continue;
            String language = value.getAsString().trim();
            if (!language.isEmpty()) languages.add(language);
        }
        return languages.toString();
    }

    static SubtitleRequest<SubtitleSearchPage> subdlSearch(Option option, SubtitleQuery query) {
        HttpUrl.Builder url = SUBDL_URL.newBuilder().addQueryParameter("api_key", option.token()).addQueryParameter("subs_per_page", LIMIT)
                .addQueryParameter("client", "custom_integration").addQueryParameter("film_name", query.title());
        if (query.isEpisode()) url.addQueryParameter("type", "tv").addQueryParameter("season_number", query.season()).addQueryParameter("episode_number", query.episode());
        return new SubtitleRequest<>(get(url), SubtitleServiceSource::readSubdl);
    }

    private static SubtitleSearchPage readSubdl(Response response) throws IOException {
        JsonObject root = JsonParser.parseString(SubtitleRequest.read(response)).getAsJsonObject();
        if (!"true".equals(Json.safeString(root, "status"))) {
            String error = Json.safeString(root, "error");
            throw new IOException(error.isEmpty() ? "Invalid SubDL response" : error);
        }
        return mapPage(array(root, "subtitles"), SubtitleServiceSource::subdlItem);
    }

    private static SubtitleSearchItem subdlItem(JsonObject subtitle) {
        HttpUrl url = SUBDL_DOWNLOAD.resolve(Json.safeString(subtitle, "url"));
        if (url == null || !url.isHttps() || !url.host().equals(SUBDL_DOWNLOAD.host()) || !SubtitleArchive.isZip("", url.toString())) return null;
        String name = first(subtitle, "release_name", Json.safeString(subtitle, "name"));
        if (name.isEmpty()) name = url.pathSegments().get(url.pathSize() - 1);
        return SubtitleSearchItem.result(Service.SUBDL, 0, name, url.toString(), Json.safeString(subtitle, "language"));
    }

    static SubtitleRequest<SubtitleSearchPage> subtitleDbSearch(SubtitleQuery query, int offset, String languages) {
        HttpUrl.Builder url = url(SUBTITLE_DB, "v1/by-title");
        if (query.isEpisode()) url.addPathSegments("season/" + query.season() + "/episode/" + query.episode());
        if (!languages.isEmpty()) url.addQueryParameter("lang", languages);
        Request request = get(url.addQueryParameter("q", query.title()).addQueryParameter("limit", LIMIT).addQueryParameter("offset", String.valueOf(offset)));
        return new SubtitleRequest<>(request, response -> readSubtitleDb(response, query, offset));
    }

    private static SubtitleSearchPage readSubtitleDb(Response response, SubtitleQuery query, int offset) throws IOException {
        if (response.code() == 404) return SubtitleSearchPage.empty();
        JsonObject subtitles = object(readObject(response, Service.SUBTITLEDB), "subtitles");
        JsonElement items = subtitles.get("items");
        if (items == null || !items.isJsonArray()) throw new IOException("Invalid SubtitleDB response");
        JsonArray rows = items.getAsJsonArray();
        Integer total = Ints.tryParse(Json.safeString(subtitles, "total"));
        int nextOffset = !rows.isEmpty() && total != null && rows.size() < total - (long) offset ? offset + rows.size() : 0;
        return SubtitleSearchPage.from(mapItems(rows, row -> subtitleDbItem(query, row)), nextOffset);
    }

    private static SubtitleSearchItem subtitleDbItem(SubtitleQuery query, JsonObject row) {
        String name = filename(first(row, "release_name", query.title()), Json.safeString(row, "format"));
        HttpUrl url = link(SUBTITLE_DB, Json.safeString(row, "download_url"), "/get/");
        return direct(Service.SUBTITLEDB, name, url, Json.safeString(row, "language"));
    }

    static SubtitleRequest<SubtitleRequest<SubtitleSearchPage>> gestdownLookup(SubtitleQuery query) {
        if (!query.isEpisode() || query.title().length() < 3) return null;
        Request request = get(url(GESTDOWN, "shows/search").addPathSegment(query.title()));
        return new SubtitleRequest<>(request, response -> gestdownSearch(response, query));
    }

    private static SubtitleRequest<SubtitleSearchPage> gestdownSearch(Response response, SubtitleQuery query) throws IOException {
        if (response.code() == 404) return null;
        JsonObject root = readObject(response, Service.GESTDOWN);
        String id = gestdownShowId(array(root, "shows"), query.title());
        if (id.isEmpty()) return null;
        Request request = get(url(GESTDOWN, "subtitles/get").addPathSegment(id).addPathSegments(query.season() + "/" + query.episode() + "/en"));
        return new SubtitleRequest<>(request, page -> readGestdown(page, query));
    }

    private static String gestdownShowId(JsonArray shows, String title) {
        String exact = findUniqueShow(shows, title, false);
        return exact.isEmpty() ? findUniqueShow(shows, title, true) : exact;
    }

    private static String findUniqueShow(JsonArray shows, String title, boolean stripYear) {
        String match = "";
        for (JsonElement element : shows) {
            if (!element.isJsonObject()) continue;
            String id = matchingShowId(element.getAsJsonObject(), title, stripYear);
            if (id.isEmpty()) continue;
            if (!match.isEmpty() && !match.equals(id)) return "";
            match = id;
        }
        return match;
    }

    private static String matchingShowId(JsonObject show, String title, boolean stripYear) {
        String name = Json.safeString(show, "name").trim();
        if (stripYear) name = TITLE_YEAR.matcher(name).replaceFirst("");
        return title.equalsIgnoreCase(name) ? Json.safeString(show, "id") : "";
    }

    private static SubtitleSearchPage readGestdown(Response response, SubtitleQuery query) throws IOException {
        if (response.code() == 404) return SubtitleSearchPage.empty();
        JsonObject root = readObject(response, Service.GESTDOWN);
        return mapPage(array(root, "matchingSubtitles"), row -> gestdownItem(query, row));
    }

    private static SubtitleSearchItem gestdownItem(SubtitleQuery query, JsonObject row) {
        if (!"true".equals(Json.safeString(row, "completed"))) return null;
        String name = String.format("%s S%sE%s %s", query.title(), query.season(), query.episode(), Json.safeString(row, "version")).trim();
        HttpUrl url = link(GESTDOWN, Json.safeString(row, "downloadUri"), "/subtitles/download/");
        return direct(Service.GESTDOWN, filename(name, "srt"), url, "en");
    }

    static SubtitleRequest<SubtitleRequest<SubtitleSearchPage>> subtisLookup(String title) {
        Request request = get(url(SUBTIS, "titles/search").addPathSegment(title));
        return new SubtitleRequest<>(request, SubtitleServiceSource::subtisSearch);
    }

    private static SubtitleRequest<SubtitleSearchPage> subtisSearch(Response response) throws IOException {
        if (response.code() == 404) return null;
        JsonObject root = readObject(response, Service.SUBTIS);
        String slug = findId(array(root, "results"), "slug", row -> "movie".equals(Json.safeString(row, "type")));
        if (slug.isEmpty()) return null;
        Request request = get(url(SUBTIS, "subtitles/movie").addPathSegment(slug));
        return new SubtitleRequest<>(request, SubtitleServiceSource::readSubtis);
    }

    private static SubtitleSearchPage readSubtis(Response response) throws IOException {
        if (response.code() == 404) return SubtitleSearchPage.empty();
        JsonObject root = readObject(response, Service.SUBTIS);
        return mapPage(array(root, "results"), row -> subtisItem(object(row, "subtitle")));
    }

    private static SubtitleSearchItem subtisItem(JsonObject row) {
        HttpUrl url = link(SUBTIS, Json.safeString(row, "subtitle_link"), "/v1/subtitle/link/");
        return direct(Service.SUBTIS, Json.safeString(row, "subtitle_file_name"), url, "");
    }

    static SubtitleRequest<SubtitleSearchPage> openSubtitlesSearch(Option option, SubtitleQuery query) {
        HttpUrl.Builder url = url(OPEN_SUBTITLES, "subtitles");
        if (query.isEpisode()) url.addQueryParameter("episode_number", query.episode());
        url.addQueryParameter("query", query.title().toLowerCase(Locale.ROOT));
        if (query.isEpisode()) url.addQueryParameter("season_number", query.season()).addQueryParameter("type", "episode");
        HttpUrl search = url.build();
        HttpUrl canonical = search.newBuilder().encodedQuery(search.encodedQuery().replace("%20", "+")).build();
        return new SubtitleRequest<>(openSubtitles(option, canonical).build(), response -> readOpenSubtitles(response, query));
    }

    private static SubtitleSearchPage readOpenSubtitles(Response response, SubtitleQuery query) throws IOException {
        JsonObject root = readObject(response, Service.OPENSUBTITLES);
        List<SubtitleSearchItem> items = new ArrayList<>();
        for (JsonElement element : array(root, "data")) if (element.isJsonObject()) addOpenSubtitlesItems(items, query, object(element.getAsJsonObject(), "attributes"));
        return SubtitleSearchPage.from(items, 0);
    }

    private static void addOpenSubtitlesItems(List<SubtitleSearchItem> items, SubtitleQuery query, JsonObject row) {
        String language = Json.safeString(row, "language");
        String release = first(row, "release", query.title());
        for (JsonElement element : array(row, "files")) if (element.isJsonObject()) addOpenSubtitlesFile(items, element.getAsJsonObject(), release, language);
    }

    private static void addOpenSubtitlesFile(List<SubtitleSearchItem> items, JsonObject file, String release, String language) {
        Integer id = Ints.tryParse(Json.safeString(file, "file_id"));
        if (id != null && id > 0) items.add(SubtitleSearchItem.result(Service.OPENSUBTITLES, id, first(file, "file_name", release), "", language));
    }

    static SubtitleRequest<SubtitleSearchItem> resolveOpenSubtitles(Option option, SubtitleSearchItem item) {
        JsonObject json = new JsonObject();
        json.addProperty("file_id", item.getId());
        json.addProperty("sub_format", "srt");
        Request request = openSubtitles(option, url(OPEN_SUBTITLES, "download").build())
                .post(RequestBody.create(json.toString(), MediaType.get("application/json"))).build();
        return new SubtitleRequest<>(request, response -> readOpenSubtitlesFile(response, item));
    }

    private static SubtitleSearchItem readOpenSubtitlesFile(Response response, SubtitleSearchItem item) throws IOException {
        JsonObject root = readObject(response, Service.OPENSUBTITLES);
        HttpUrl url = HttpUrl.parse(Json.safeString(root, "link"));
        if (url == null || !url.isHttps()) throw new IOException("Invalid OpenSubtitles download link");
        String name = filename(first(root, "file_name", item.getName()), "srt");
        return SubtitleSearchItem.result(Service.OPENSUBTITLES, item.getId(), name, url.toString(), item.getLang());
    }

    private static Request.Builder openSubtitles(Option option, HttpUrl url) {
        return new Request.Builder().url(url).header("Api-Key", option.token())
                .header("User-Agent", "FongMi TV v" + BuildConfig.VERSION_NAME).header("Accept", "application/json");
    }

    static SubtitleRequest<SubtitleRequest<SubtitleSearchPage>> subSourceLookup(Option option, SubtitleQuery query) {
        HttpUrl.Builder url = url(SUB_SOURCE, "movies/search").addQueryParameter("searchType", "text").addQueryParameter("q", query.title());
        if (query.isEpisode()) url.addQueryParameter("season", query.season());
        Request request = subSource(option, url.build());
        return new SubtitleRequest<>(request, response -> subSourceSearch(response, option, query));
    }

    private static SubtitleRequest<SubtitleSearchPage> subSourceSearch(Response response, Option option, SubtitleQuery query) throws IOException {
        JsonArray movies = readSubSource(response);
        String type = query.isEpisode() ? "tvseries" : "movie";
        String id = findId(movies, "movieId", row -> type.equals(Json.safeString(row, "type")));
        if (id.isEmpty()) return null;
        HttpUrl url = url(SUB_SOURCE, "subtitles").addQueryParameter("movieId", id).addQueryParameter("limit", LIMIT).build();
        return new SubtitleRequest<>(subSource(option, url), page -> mapPage(readSubSource(page), row -> subSourceItem(query, row)));
    }

    private static SubtitleSearchItem subSourceItem(SubtitleQuery query, JsonObject row) {
        String id = Json.safeString(row, "subtitleId");
        if (id.isEmpty()) return null;
        List<String> releases = new ArrayList<>();
        for (JsonElement element : array(row, "releaseInfo")) if (element.isJsonPrimitive()) releases.add(element.getAsString());
        if (query.isEpisode() && releases.stream().noneMatch(query::matchesEpisode)) return null;
        String name = releases.isEmpty() ? query.title() + " " + id : String.join(" ", releases);
        HttpUrl url = url(SUB_SOURCE, "subtitles").addPathSegment(id).addPathSegment("download").build();
        return direct(Service.SUBSOURCE, filename(name, "zip"), url, Json.safeString(row, "language"));
    }

    static Request subSourceDownload(Option option, String url) {
        HttpUrl link = link(SUB_SOURCE, url, "/api/v1/subtitles/");
        if (link == null || !link.encodedPath().endsWith("/download")) throw new IllegalArgumentException("Invalid SubSource download link");
        return subSource(option, link);
    }

    private static Request subSource(Option option, HttpUrl url) {
        return new Request.Builder().url(url).header("X-API-Key", option.token()).build();
    }

    private static JsonArray readSubSource(Response response) throws IOException {
        JsonObject root = readObject(response, Service.SUBSOURCE);
        if (!"true".equals(Json.safeString(root, "success"))) throw new IOException("Invalid SubSource response");
        return array(root, "data");
    }

    private static SubtitleSearchPage mapPage(JsonArray rows, Function<JsonObject, SubtitleSearchItem> mapper) {
        return SubtitleSearchPage.from(mapItems(rows, mapper), 0);
    }

    private static List<SubtitleSearchItem> mapItems(JsonArray rows, Function<JsonObject, SubtitleSearchItem> mapper) {
        List<SubtitleSearchItem> items = new ArrayList<>();
        for (JsonElement element : rows) {
            if (!element.isJsonObject()) continue;
            SubtitleSearchItem item = mapper.apply(element.getAsJsonObject());
            if (item != null) items.add(item);
        }
        return items;
    }

    private static SubtitleSearchItem direct(Service service, String name, HttpUrl url, String language) {
        if (url == null || !SubtitleArchive.isSupported(name, url.toString())) return null;
        return SubtitleSearchItem.result(service, 0, name, url.toString(), language);
    }

    private static String filename(String name, String format) {
        if (format.isEmpty() || name.toLowerCase(Locale.ROOT).endsWith("." + format.toLowerCase(Locale.ROOT))) return name;
        return name + "." + format;
    }

    private static String findId(JsonArray rows, String key, Predicate<JsonObject> matches) {
        for (JsonElement element : rows) {
            if (!element.isJsonObject()) continue;
            JsonObject row = element.getAsJsonObject();
            String id = Json.safeString(row, key);
            if (!id.isEmpty() && matches.test(row)) return id;
        }
        return "";
    }

    private static String first(JsonObject object, String key, String fallback) {
        String value = Json.safeString(object, key);
        return value.isEmpty() ? fallback : value;
    }

    private static JsonObject readObject(Response response, Service service) throws IOException {
        JsonElement value = JsonParser.parseString(SubtitleRequest.read(response));
        if (!value.isJsonObject()) throw new IOException("Invalid " + service.name() + " response");
        return value.getAsJsonObject();
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }

    private static HttpUrl link(HttpUrl origin, String value, String prefix) {
        if (value.isEmpty()) return null;
        HttpUrl url = origin.resolve(value);
        if (url == null || !url.isHttps() || !url.host().equals(origin.host()) || url.port() != origin.port() || !url.encodedPath().startsWith(prefix)) return null;
        return url;
    }

    private static HttpUrl.Builder url(HttpUrl base, String path) {
        return base.newBuilder().addPathSegments(path);
    }

    private static Request get(HttpUrl.Builder url) {
        return new Request.Builder().url(url.build()).build();
    }
}
