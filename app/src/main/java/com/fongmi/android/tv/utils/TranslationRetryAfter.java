package com.fongmi.android.tv.utils;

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
        long now = System.nanoTime();
        return RETRY_AT.computeIfPresent(url, (endpoint, retryAt) -> retryAt - now > 0 ? retryAt : null) != null;
    }

    public static void record(HttpUrl url, Headers headers) {
        String value = headers.get("Retry-After");
        if (value == null) return;
        try {
            recordDelay(url, Long.parseLong(value));
        } catch (NumberFormatException notDelay) {
            Date date = headers.getDate("Retry-After");
            if (date != null) recordDelayNanos(url, TimeUnit.MILLISECONDS.toNanos(date.getTime() - System.currentTimeMillis()));
        }
    }

    public static void recordDelay(HttpUrl url, long seconds) {
        recordDelayNanos(url, TimeUnit.SECONDS.toNanos(seconds));
    }

    private static void recordDelayNanos(HttpUrl url, long delay) {
        if (delay <= 0) return;
        long now = System.nanoTime();
        RETRY_AT.compute(url, (endpoint, retryAt) -> retryAt != null && retryAt - now >= delay ? retryAt : now + delay);
    }
}
