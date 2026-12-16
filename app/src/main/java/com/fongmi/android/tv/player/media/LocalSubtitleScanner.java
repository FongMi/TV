package com.fongmi.android.tv.player.media;

import android.net.Uri;

import androidx.media3.common.text.SidecarSubtitleFiles;

import com.fongmi.android.tv.bean.Sub;
import com.fongmi.android.tv.utils.FileChooser;
import com.fongmi.android.tv.utils.SubtitleFile;
import com.github.catvod.utils.UriUtil;

import java.io.File;
import java.util.List;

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
        return SidecarSubtitleFiles.find(video, SubtitleFile::isSubtitle, true);
    }

    private static Sub toSub(File file) {
        String name = SidecarSubtitleFiles.getBasename(file.getName());
        return Sub.from(name, Uri.fromFile(file).toString(), "", SubtitleFile.getMimeType(file.getName()));
    }
}
