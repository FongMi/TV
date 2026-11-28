package com.fongmi.android.tv.bean;

import com.fongmi.android.tv.setting.SubtitleServiceSetting.Service;
import com.fongmi.android.tv.utils.SubtitleArchive;
import com.fongmi.android.tv.utils.SubtitleFile;
import com.github.catvod.utils.UriUtil;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class SubtitleSearchItem {

    private final int id;
    private final String name;
    private final String url;
    private final String lang;
    private final Service service;

    private SubtitleSearchItem(int id, String name, String url, String lang, Service service) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.lang = lang;
        this.service = service;
    }

    public static SubtitleSearchItem from(int id, String name, String url, String lang) {
        return new SubtitleSearchItem(id, name, url, lang, null);
    }

    public static SubtitleSearchItem result(Service service, int id, String name, String url, String lang) {
        return new SubtitleSearchItem(id, name, url, lang, service);
    }

    public static List<SubtitleSearchItem> fromFiles(List<File> files, String lang) {
        List<SubtitleSearchItem> items = new ArrayList<>();
        for (File file : files) items.add(from(0, file.getName(), file.getAbsolutePath(), lang));
        return items;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name == null || name.isEmpty() ? String.valueOf(id) : name;
    }

    public String getUrl() {
        return url == null ? "" : url;
    }

    public String getLang() {
        return lang == null ? "" : lang;
    }

    public String getText() {
        return getLang().isEmpty() ? getName() : getName() + " - " + getLang();
    }

    public Service getService() {
        return service;
    }

    public boolean hasUrl() {
        return !getUrl().isEmpty();
    }

    public boolean isZip() {
        return SubtitleArchive.isZip(getName(), getUrl());
    }

    public boolean isRemote() {
        String scheme = UriUtil.scheme(getUrl());
        return scheme.equals("http") || scheme.equals("https");
    }

    public Sub toSub() {
        return Sub.from(getName(), getUrl(), getLang(), SubtitleFile.getMimeType(getUrl()));
    }
}
