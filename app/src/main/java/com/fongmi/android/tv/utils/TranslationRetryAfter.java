package com.fongmi.android.tv.utils;

import android.os.SystemClock;

import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.Headers;
import okhttp3.HttpUrl;

public final class TranslationRetryAfter {

    private static final Map<HttpUrl, Long> RETRY_AT = new ConcurrentHashMap<>();

    private TranslationRetryAfter() {
    }

    public static boolean isWaiting(HttpUrl url) {
        return remainingMillis(url) > 0;
    }

    public static long remainingMillis(HttpUrl url) {
        Long retryAt = RETRY_AT.get(url);
        if (retryAt == null) return 0;
        long now = SystemClock.elapsedRealtime();
        Long current = RETRY_AT.computeIfPresent(url, (endpoint, deadline) -> deadline > now ? deadline : null);
        return current == null ? 0 : current - now;
    }

    public static void record(HttpUrl url, Headers headers) {
        recordDelayMillis(url, delayMillis(headers));
    }

    public static long delayMillis(Headers headers) {
        String value = headers.get("Retry-After");
        if (value == null) return -1;
        try {
            return Math.max(-1, TimeUnit.SECONDS.toMillis(Long.parseLong(value)));
        } catch (NumberFormatException notDelay) {
            Date date = headers.getDate("Retry-After");
            return date == null ? -1 : Math.max(0, date.getTime() - System.currentTimeMillis());
        }
    }

    public static void recordDelay(HttpUrl url, long seconds) {
        recordDelayMillis(url, TimeUnit.SECONDS.toMillis(seconds));
    }

    private static void recordDelayMillis(HttpUrl url, long delay) {
        if (delay <= 0) return;
        long now = SystemClock.elapsedRealtime();
        RETRY_AT.merge(url, now + Math.min(delay, Long.MAX_VALUE - now), Math::max);
    }
}
