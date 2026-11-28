package com.fongmi.android.tv.utils;

import androidx.media3.common.MimeTypes;

import com.github.catvod.utils.UriUtil;

import java.util.Locale;
import java.util.Map;

public final class SubtitleFile {

    private static final Map<String, String> MIME_TYPES = Map.of(
            ".srt", MimeTypes.APPLICATION_SUBRIP,
            ".ass", MimeTypes.TEXT_SSA,
            ".ssa", MimeTypes.TEXT_SSA,
            ".vtt", MimeTypes.TEXT_VTT,
            ".ttml", MimeTypes.APPLICATION_TTML,
            ".xml", MimeTypes.APPLICATION_TTML,
            ".dfxp", MimeTypes.APPLICATION_TTML);

    public static boolean isSubtitle(String path) {
        return isSubtitleExtension(getExtension(path));
    }

    public static String getMimeType(String path) {
        if (path == null || path.isEmpty()) return "";
        return MIME_TYPES.getOrDefault(getExtension(path), MimeTypes.APPLICATION_SUBRIP);
    }

    public static String getMimeType(String name, String path) {
        String mimeType = MIME_TYPES.get(getExtension(name));
        if (mimeType != null) return mimeType;
        return getMimeType(path == null || path.isEmpty() ? name : path);
    }

    static String getExtension(String text) {
        if (text == null || text.isEmpty()) return "";
        String path = text.trim();
        if (path.contains("://")) path = UriUtil.stripQueryAndFragment(path);
        int index = path.lastIndexOf('.');
        return index < 0 ? "" : path.substring(index).toLowerCase(Locale.ROOT);
    }

    static boolean isSubtitleExtension(String extension) {
        return MIME_TYPES.containsKey(extension);
    }
}
