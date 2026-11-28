package com.fongmi.android.tv.utils;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.text.SubtitleOffsets;

public final class SubtitleOffsetUtil {

    public static final long MAX_OFFSET_MS = 300_000;
    public static final long MAX_AUDIO_TRANSLATION_OFFSET_MS = 5_000;

    private SubtitleOffsetUtil() {
    }

    @Nullable
    public static SubtitleOffsets shift(SubtitleOffsets previous, long deltaMs, boolean primary, boolean secondary) {
        long main = primary ? shift(previous.primaryMs, deltaMs) : previous.primaryMs;
        long sub = secondary ? shift(previous.secondaryMs, deltaMs) : previous.secondaryMs;
        return main == C.TIME_UNSET || sub == C.TIME_UNSET ? null : new SubtitleOffsets(main, sub);
    }

    public static long shift(long previousMs, long deltaMs) {
        try {
            long result = Math.addExact(previousMs, deltaMs);
            return result < -MAX_OFFSET_MS || result > MAX_OFFSET_MS ? C.TIME_UNSET : result;
        } catch (ArithmeticException e) {
            return C.TIME_UNSET;
        }
    }
}
