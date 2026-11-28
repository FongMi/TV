package com.fongmi.android.tv.api;

import android.text.TextUtils;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.AssrtResponse;
import com.fongmi.android.tv.bean.SubtitleSearchItem;
import com.fongmi.android.tv.bean.SubtitleSearchPage;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Option;
import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.ResUtil;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.github.catvod.utils.Trans;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import okhttp3.HttpUrl;
import okhttp3.Request;

final class AssrtSource {

    private static final int PAGE_SIZE = 15;

    private static final HttpUrl SEARCH = HttpUrl.get("https://api.assrt.net/v1/sub/search");
    private static final HttpUrl DETAIL = HttpUrl.get("https://api.assrt.net/v1/sub/detail");

    static SubtitleRequest<SubtitleSearchPage> search(Option option, String keyword, int pos) {
        HttpUrl url = SEARCH.newBuilder().addQueryParameter("token", option.token()).addQueryParameter("q", Trans.t2s(false, keyword))
                .addQueryParameter("cnt", String.valueOf(PAGE_SIZE)).addQueryParameter("pos", String.valueOf(pos)).addQueryParameter("filelist", "1").build();
        return new SubtitleRequest<>(new Request.Builder().url(url).build(), response -> parseSearch(SubtitleRequest.read(response), pos));
    }

    static SubtitleRequest<List<SubtitleSearchItem>> detail(Option option, int subtitleId) {
        HttpUrl url = DETAIL.newBuilder().addQueryParameter("token", option.token()).addQueryParameter("id", String.valueOf(subtitleId)).build();
        return new SubtitleRequest<>(new Request.Builder().url(url).build(), response -> parseDetail(SubtitleRequest.read(response)));
    }

    private static SubtitleSearchPage parseSearch(String text, int pos) throws IOException {
        List<AssrtResponse.Subtitle> subtitles = parse(text).getSubtitles();
        List<SubtitleSearchItem> items = subtitles.stream().map(AssrtSource::searchItem).filter(Objects::nonNull).toList();
        return SubtitleSearchPage.from(items, subtitles.size() >= PAGE_SIZE ? pos + subtitles.size() : 0);
    }

    private static List<SubtitleSearchItem> parseDetail(String text) throws IOException {
        List<SubtitleSearchItem> items = parse(text).getSubtitles().stream().flatMap(subtitle -> detailItems(subtitle).stream()).toList();
        if (items.isEmpty()) throw new IOException(ResUtil.getString(R.string.error_empty));
        return items;
    }

    private static AssrtResponse parse(String text) throws IOException {
        AssrtResponse response = AssrtResponse.from(text);
        String error = response.getError();
        if (!TextUtils.isEmpty(error)) throw new IOException(error);
        return response;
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
        if (HttpUrl.parse(url) == null || !SubtitleArchive.isSupported(name, url)) return;
        items.add(SubtitleSearchItem.from(subtitle.getId(), name, url, subtitle.getLanguage()));
    }

    private static boolean hasSearchFiles(AssrtResponse.Subtitle subtitle) {
        return !subtitle.hasFileList() || subtitle.getFiles().stream().anyMatch(file -> SubtitleArchive.isSupported(file.getName(), ""));
    }

    private static String first(String... values) {
        for (String value : values) if (!TextUtils.isEmpty(value)) return value;
        return "";
    }
}
