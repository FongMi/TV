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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.Request;
import okhttp3.Response;

final class AssrtMirrorSource {

    private static final List<HttpUrl> HOSTS = List.of(HttpUrl.get("https://2.assrt.net/"), HttpUrl.get("https://secure.assrt.net/"));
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
        Document document = Jsoup.parse(SubtitleRequest.read(response));
        HttpUrl base = response.request().url();
        List<SubtitleSearchItem> items = new ArrayList<>();
        for (Element row : document.select(".subitem")) {
            SubtitleSearchItem item = searchItem(row, base);
            if (item != null) items.add(item);
        }
        return SubtitleSearchPage.from(items, 0);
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
        Element link = Jsoup.parse(SubtitleRequest.read(response)).selectFirst("a#btn_download[href]");
        HttpUrl url = link == null ? null : getDownloadUrl(response.request().url(), link.attr("href"));
        if (url == null) throw new IOException(ResUtil.getString(R.string.error_empty));
        return List.of(SubtitleSearchItem.from(id, url.pathSegments().get(url.pathSize() - 1), url.toString(), ""));
    }

    private static HttpUrl getDownloadUrl(HttpUrl base, String path) {
        if (!path.startsWith("/download/")) return null;
        HttpUrl url = base.resolve(path);
        if (url == null || !url.host().equals(base.host()) || !url.encodedPath().startsWith("/download/")) return null;
        return SubtitleArchive.isSupported("", url.toString()) ? url : null;
    }
}
