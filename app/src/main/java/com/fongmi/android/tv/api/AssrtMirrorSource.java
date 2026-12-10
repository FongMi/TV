package com.fongmi.android.tv.api;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.github.catvod.utils.Trans;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

final class AssrtMirrorSource {

    static final List<HttpUrl> HOSTS = List.of(HttpUrl.get("https://secure.assrt.net/"), HttpUrl.get("https://assrt.net/"), HttpUrl.get("https://2.assrt.net/"));
    private static final String DOWNLOAD_LINK = "a#downsubbtn, a#btn_download";
    private static final Pattern DOWNLOAD = Pattern.compile("location\\.href\\s*=\\s*'(/download/[^']+)'");

    static List<SubtitleRequest<SubtitleSearchPage>> search(String keyword, int pos) {
        if (pos != 0) return List.of();
        String query = Trans.t2s(false, keyword);
        return HOSTS.stream().map(host -> new SubtitleRequest<>(new Request.Builder().url(host.newBuilder().addPathSegment("sub")
                .addPathSegment("").addQueryParameter("searchword", query).build()).build(), AssrtMirrorSource::parseSearch)).toList();
    }

    static List<SubtitleRequest<List<SubtitleSearchItem>>> detail(int id) {
        String path = "xml/sub/" + id / 1000 + "/" + id + ".xml";
        return HOSTS.stream().map(host -> new SubtitleRequest<>(new Request.Builder().url(host.newBuilder().addPathSegments(path).build()).build(),
                response -> parseDetail(response, id))).toList();
    }

    private static SubtitleSearchPage parseSearch(Response response) throws IOException {
        String body = AssrtSource.readBody(response);
        Document document = Jsoup.parse(body);
        HttpUrl base = response.request().url();
        var rows = document.select(".subitem");
        List<SubtitleSearchItem> items = rows.stream().map(row -> searchItem(row, base)).filter(Objects::nonNull).toList();
        Element count = document.getElementById("result-count");
        if (rows.isEmpty() && count == null) checkUnavailablePage(body);
        if (items.isEmpty() && !isEmptySearch(count)) throw new IOException("Invalid ASSRT mirror search response");
        return SubtitleSearchPage.from(items.stream().filter(item -> SubtitleArchive.isSupported("", item.getUrl())).toList(), 0);
    }

    private static boolean isEmptySearch(Element count) {
        return count != null && count.text().startsWith("找到0条匹配");
    }

    private static void checkUnavailablePage(String body) throws IOException {
        if (AssrtSource.isHtmlDocument(body)) throw new AssrtSource.UnavailableException(new IOException("Unexpected ASSRT mirror page"));
    }

    private static SubtitleSearchItem searchItem(Element row, HttpUrl base) {
        Element title = row.selectFirst("a.introtitle");
        Element download = row.selectFirst("a#downsubbtn");
        if (title == null || download == null) return null;
        Matcher match = DOWNLOAD.matcher(download.attr("onclick"));
        if (!match.find()) return null;
        HttpUrl url = getDownloadUrl(base, match.group(1));
        return url == null ? null : SubtitleSearchItem.result(Service.ASSRT, 0, title.text(), url.toString(), "");
    }

    private static List<SubtitleSearchItem> parseDetail(Response response, int id) throws IOException {
        String body = AssrtSource.readBody(response);
        Document document = Jsoup.parse(body);
        var links = document.select(DOWNLOAD_LINK);
        if (links.isEmpty()) checkUnavailablePage(body);
        Element link = links.stream().filter(element -> element.hasAttr("href")).findFirst().orElse(null);
        HttpUrl url = link == null ? null : getDownloadUrl(response.request().url(), link.attr("href"));
        if (url == null || AssrtDownloadSource.subtitleId(url) != id || !SubtitleArchive.isSupported("", url.toString())) throw new IOException(ResUtil.getString(R.string.error_empty));
        return List.of(SubtitleSearchItem.result(Service.ASSRT, id, AssrtDownloadSource.filename(url), url.toString(), ""));
    }

    private static HttpUrl getDownloadUrl(HttpUrl base, String path) {
        if (!path.startsWith("/download/")) return null;
        HttpUrl url = base.resolve(path);
        if (url == null || !url.host().equals(base.host()) || !url.encodedPath().startsWith("/download/")) return null;
        return AssrtDownloadSource.downloadUrl(url);
    }
}
