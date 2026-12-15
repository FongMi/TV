package com.fongmi.android.tv.player.media;

import android.net.Uri;

import com.fongmi.android.tv.player.media.MediaSegment;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class ConcatenatingUrl {

    public static boolean matches(String url) {
        return url != null && url.contains("***") && url.contains("|||");
    }

    public static boolean isValid(String url) {
        if (!matches(url)) return true;
        try {
            parse(url, Uri::parse);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static List<MediaSegment> parse(String url, Function<String, Uri> toUri) {
        if (!matches(url)) return List.of();
        List<MediaSegment> segments = new ArrayList<>();
        long durationMs = 0;
        for (String entry : url.split("\\*\\*\\*", -1)) {
            MediaSegment segment = parseSegment(entry, toUri);
            durationMs = segment.endPositionMs(durationMs);
            segments.add(segment);
        }
        return List.copyOf(segments);
    }

    private static MediaSegment parseSegment(String entry, Function<String, Uri> toUri) {
        int separator = entry.lastIndexOf("|||");
        if (separator <= 0) throw new IllegalArgumentException("Missing segment URL or duration");
        String source = entry.substring(0, separator).trim();
        long lengthMs = Long.parseLong(entry.substring(separator + 3).trim());
        if (source.isEmpty()) throw new IllegalArgumentException("Invalid segment URL");
        return new MediaSegment(toUri.apply(source), lengthMs);
    }
}
