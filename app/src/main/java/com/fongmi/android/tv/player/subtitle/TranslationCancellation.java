package com.fongmi.android.tv.player.subtitle;

import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;

final class TranslationCancellation {

    private final long startedAtNanos = System.nanoTime();
    private final long cueBudgetNanos;
    private long callDeadlineNanos;
    private volatile boolean cancelled;
    private volatile boolean timedOut;
    private final Map<Thread, Call> calls = new HashMap<>();

    TranslationCancellation() {
        cueBudgetNanos = 0;
    }

    TranslationCancellation(long cueBudgetMs) {
        cueBudgetNanos = TimeUnit.MILLISECONDS.toNanos(cueBudgetMs);
        callDeadlineNanos = startedAtNanos + cueBudgetNanos;
    }

    boolean isLive() {
        return cueBudgetNanos > 0;
    }

    long remainingMillis() {
        if (!isLive()) return Long.MAX_VALUE;
        return TimeUnit.NANOSECONDS.toMillis(Math.max(0, cueBudgetNanos - (System.nanoTime() - startedAtNanos)));
    }

    void reserveTimeForFallback(long millis) {
        if (isLive()) callDeadlineNanos = startedAtNanos + cueBudgetNanos - TimeUnit.MILLISECONDS.toNanos(millis);
    }

    synchronized Call track(Call call) {
        calls.put(Thread.currentThread(), call);
        if (isLive()) call.timeout().deadlineNanoTime(callDeadlineNanos);
        if (cancelled || Thread.currentThread().isInterrupted()) call.cancel();
        return call;
    }

    synchronized void untrack(Call call) {
        calls.remove(Thread.currentThread(), call);
    }

    synchronized void cancelCalls() {
        for (Call call : calls.values()) call.cancel();
    }

    void cancel() {
        cancel(false);
    }

    synchronized void cancel(boolean timedOut) {
        this.timedOut = timedOut;
        cancelled = true;
        cancelCalls();
        notifyAll();
    }

    boolean isCancelled() {
        return cancelled;
    }

    boolean wasAborted() {
        return (cancelled || Thread.currentThread().isInterrupted()) && !timedOut;
    }

    void check() throws InterruptedIOException {
        if (isCancelled() || Thread.currentThread().isInterrupted() || remainingMillis() == 0) throw new InterruptedIOException();
    }

    synchronized void awaitRetry(long delayMs) throws InterruptedIOException {
        long startedAt = System.nanoTime();
        long remainingMs = delayMs;
        while (remainingMs > 0) {
            check();
            long waitMs = Math.min(remainingMs, remainingMillis());
            if (waitMs == 0) throw new InterruptedIOException();
            try {
                wait(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                check();
            }
            remainingMs = delayMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
        }
        check();
    }
}
