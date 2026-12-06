package com.fongmi.android.tv.player.subtitle;

import android.os.SystemClock;

import androidx.annotation.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

final class AudioTranslationRateLimit {

    private static final Map<String, Wait> RETRY_AT = new ConcurrentHashMap<>();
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
        Wait wait = currentWait(now);
        return wait == null ? 0 : wait.untilMs() - now;
    }

    void check() throws SubtitleTranslationProvider.RateLimitedException {
        Wait wait = currentWait(SystemClock.elapsedRealtime());
        if (wait != null) throw new SubtitleTranslationProvider.RateLimitedException(wait.known());
    }

    boolean record(long retryMs) {
        long now = SystemClock.elapsedRealtime();
        long delay = retryMs < 0 ? DEFAULT_RETRY_MS : retryMs;
        Wait wait = new Wait(now + Math.min(delay, Long.MAX_VALUE - now), retryMs >= 0);
        return RETRY_AT.merge(scope, wait, Wait::later).known();
    }

    @Nullable
    private Wait currentWait(long now) {
        return RETRY_AT.computeIfPresent(scope, (key, wait) -> wait.untilMs() > now ? wait : null);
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

    private record Wait(long untilMs, boolean known) {

        private static Wait later(Wait first, Wait second) {
            if (first.untilMs() == second.untilMs()) return first.known() ? first : second;
            return first.untilMs() > second.untilMs() ? first : second;
        }
    }
}
