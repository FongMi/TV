package com.fongmi.android.tv.player.subtitle;

import android.os.SystemClock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class AudioTranslationRateLimit {

    private static final Map<String, Long> RETRY_AT = new ConcurrentHashMap<>();
    private static final long DEFAULT_RETRY_MS = 2_000;
    static final long SHORT_RETRY_MS = 3_000;
    private static final long MIN_FALLBACK_MS = 30_000;
    private static final long MAX_FALLBACK_MS = 300_000;

    private final String scope;
    private long recoveryAt;
    private long fallbackMs = MIN_FALLBACK_MS;
    private long recoveredAt = -1;

    AudioTranslationRateLimit(String scope) {
        this.scope = scope;
    }

    long remainingMs() {
        long now = SystemClock.elapsedRealtime();
        Long retryAt = RETRY_AT.computeIfPresent(scope, (key, deadline) -> deadline > now ? deadline : null);
        return retryAt == null ? 0 : retryAt - now;
    }

    void check() throws SubtitleTranslationProvider.RateLimitedException {
        long delay = remainingMs();
        if (delay > 0) throw new SubtitleTranslationProvider.RateLimitedException(delay, false);
    }

    void record(long retryMs) {
        long now = SystemClock.elapsedRealtime();
        long delay = retryMs < 0 ? DEFAULT_RETRY_MS : retryMs;
        RETRY_AT.merge(scope, now + Math.min(delay, Long.MAX_VALUE - now), Math::max);
    }

    long deferRecovery() {
        long now = SystemClock.elapsedRealtime();
        if (recoveredAt >= 0 && now - recoveredAt >= MAX_FALLBACK_MS) fallbackMs = MIN_FALLBACK_MS;
        recoveredAt = -1;
        recoveryAt = now + fallbackMs;
        fallbackMs = Math.min(MAX_FALLBACK_MS, fallbackMs * 2);
        return Math.max(recoveryAt - now, remainingMs());
    }

    boolean canRecover() {
        return SystemClock.elapsedRealtime() >= recoveryAt && remainingMs() == 0;
    }

    void recovered() {
        recoveredAt = SystemClock.elapsedRealtime();
    }
}
