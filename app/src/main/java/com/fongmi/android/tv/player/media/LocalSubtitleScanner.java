package com.fongmi.android.tv.player.media;

import android.net.Uri;

import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.SubtitleFile;
import com.github.catvod.utils.UriUtil;

import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class LocalSubtitleScanner {

    private LocalSubtitleScanner() {
    }

    public static List<Sub> scan(String url) {
        return findFiles(url).stream().map(LocalSubtitleScanner::toSub).toList();
    }

    static List<File> findFiles(String url) {
        File video = FileChooser.getLocalFile(UriUtil.uri(url));
        return video == null ? List.of() : findFiles(video);
    }

    static List<File> findFiles(File video) {
        File parent = video.isFile() ? video.getParentFile() : null;
        File[] files = parent == null ? null : parent.listFiles();
        if (files == null) return List.of();
        String basename = getBasename(video);
        String target = basename.toLowerCase(Locale.ROOT);
        String prefix = target + ".";
        List<File> matching = new ArrayList<>();
        List<File> others = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile() || !SubtitleFile.isSubtitle(file.getName())) continue;
            String name = getBasename(file).toLowerCase(Locale.ROOT);
            if (name.equals(target) || name.startsWith(prefix)) matching.add(file);
            else others.add(file);
        }
        Comparator<File> order = Comparator.comparing((File file) -> !getBasename(file).equalsIgnoreCase(basename)).thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER);
        return (matching.isEmpty() ? others : matching).stream().sorted(order).toList();
    }

    private static String getBasename(File file) {
        String name = file.getName();
        int index = name.lastIndexOf('.');
        return index == -1 ? name : name.substring(0, index);
    }

    private static Sub toSub(File file) {
        String name = getBasename(file);
        return Sub.from(name, Uri.fromFile(file).toString(), "", SubtitleFile.getMimeType(file.getName()));
    }
}
