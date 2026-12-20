package com.fongmi.android.tv.playback.vod;

import androidx.media3.common.C;

import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.SkipSegment;

final class VodSkipPolicy {

    private VodSkipPolicy() {
    }

    static long startPositionMs(History history, Result result, long resumePositionMs) {
        long position = Math.max(openingPositionMs(history, result), resumePositionMs);
        return result.hasPosition() ? Math.max(position, result.getPosition()) : position;
    }

    static long openingPositionMs(History history, Result result) {
        long opening = history == null ? C.TIME_UNSET : history.getOpening();
        if (!History.isAutoSkip(opening)) return opening;
        long position = C.TIME_UNSET;
        for (SkipSegment segment : result.getSkipSegments()) if (segment != null && segment.isOpening() && segment.isValid() && segment.getStart() == 0) position = Math.max(position, segment.getEnd());
        return position;
    }

    static SkipSegment activeSegment(History history, Result result, long positionMs) {
        if (positionMs < 0) return null;
        for (SkipSegment segment : result.getSkipSegments()) if (isEnabled(history, segment) && segment.contains(positionMs)) return segment;
        return null;
    }

    static boolean isEnabled(History history, SkipSegment segment) {
        if (segment == null || !segment.isValid()) return false;
        if (segment.isMiddle()) return true;
        long opening = history == null ? C.TIME_UNSET : history.getOpening();
        long ending = history == null ? C.TIME_UNSET : history.getEnding();
        return segment.isOpening() && History.isAutoSkip(opening) || segment.isEnding() && History.isAutoSkip(ending);
    }
}
