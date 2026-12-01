package com.fongmi.android.tv.player.subtitle;

import java.io.InterruptedIOException;

import okhttp3.Call;

final class TranslationCancellation {

    private volatile boolean cancelled;
    private Call call;

    synchronized Call track(Call call) {
        this.call = call;
        if (cancelled) call.cancel();
        return call;
    }

    synchronized void cancel() {
        cancelled = true;
        if (call != null) call.cancel();
    }

    boolean isCancelled() {
        return cancelled;
    }

    void check() throws InterruptedIOException {
        if (isCancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
}
