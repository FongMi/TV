package com.fongmi.android.tv.player.subtitle;

import android.util.Log;
import android.util.LruCache;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.utils.Notify;

import java.io.IOException;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

public final class LiveSubtitleTranslation {

    private static final String TAG = "TV-LiveSubtitleTranslation";
    private static final long MAX_CUE_REQUEST_MS = 2_500;

    private final SubtitleTranslationServices.Resolver service;
    @Nullable private Session session;
    @Nullable private Request pending;

    public LiveSubtitleTranslation() {
        this(SubtitleTranslationServices::current);
    }

    LiveSubtitleTranslation(SubtitleTranslationProvider provider) {
        this(() -> new SubtitleTranslationServices.Selection(provider, ""));
    }

    private LiveSubtitleTranslation(SubtitleTranslationServices.Resolver service) {
        this.service = service;
    }

    public boolean isRunning() {
        return session != null;
    }

    @Nullable
    public Service getService() {
        return session == null ? null : session.provider.service();
    }

    @Nullable
    public String getLanguage() {
        return session == null ? null : session.language;
    }

    public boolean setLanguage(String language) {
        Session current = session;
        if (current == null || !current.isCurrent.getAsBoolean()) return false;
        if (current.language.equals(language)) return true;
        SubtitleTranslationProvider provider = resolveProvider();
        if (provider == null) return false;
        session = null;
        clearCue(current);
        session = new Session(provider, language, current.isCurrent, current.input, current.remainingCueMs, current.output, current.onStopped);
        onInputChanged();
        return true;
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onReady, Runnable onStopped) {
        return start(language, isCurrent, input, text -> Long.MAX_VALUE, output, onReady, onStopped);
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, ToLongFunction<String> remainingCueMs,
                         Consumer<String> output, Runnable onReady, Runnable onStopped) {
        SubtitleTranslationProvider provider = resolveProvider();
        if (provider == null) return false;
        cancel();
        session = new Session(provider, language, isCurrent, input, remainingCueMs, output, onStopped);
        onReady.run();
        onInputChanged();
        return true;
    }

    @Nullable
    private SubtitleTranslationProvider resolveProvider() {
        try {
            return service.resolve().provider();
        } catch (IOException e) {
            Notify.show(SubtitleTranslationServices.errorMessage(e));
            return null;
        }
    }

    public void cancelIfStale() {
        if (session != null && !session.isCurrent.getAsBoolean()) cancel();
    }

    private void clearCue(@Nullable Session previous) {
        cancelPending();
        if (previous != null) previous.output.accept("");
    }

    public void cancel() {
        Session previous = session;
        session = null;
        clearCue(previous);
        if (previous != null) previous.onStopped.run();
    }

    public void onInputChanged() {
        cancelIfStale();
        Session current = session;
        if (current == null) return;
        String text = current.readCue();
        if (text != null) updateCue(current, text);
    }

    private void updateCue(Session current, String text) {
        if (!text.equals(current.cue)) request(current, text);
        else if (pending != null && pending.deferredFailure != null) stopOnFailure(pending.deferredFailure);
    }

    private void request(Session current, String text) {
        cancelPending();
        current.cue = text;
        String cached = text.isEmpty() ? "" : current.cache.get(text);
        if (cached != null) {
            current.output.accept(cached);
            return;
        }
        long budgetMs = Math.min(MAX_CUE_REQUEST_MS, current.remainingCueMs.applyAsLong(text));
        Request request = budgetMs > 0 ? new Request(current, text, budgetMs) : null;
        pending = request;
        current.output.accept(text);
        if (request != null && isActiveRequest(current, request)) request.start();
    }

    private void translate(Session current, Request request, String text) {
        try {
            String result = current.provider.translate(text, current.language, request.cancel);
            App.post(() -> publish(current, request, text, result));
        } catch (IOException | RuntimeException e) {
            App.post(() -> fail(current, request, text, e));
        }
    }

    private void publish(Session current, Request request, String text, String translated) {
        if (!isActiveRequest(current, request)) return;
        finishPending();
        if (request.cancel.remainingMillis() == 0) return;
        current.cache.put(text, translated);
        if (text.equals(current.readCue())) current.output.accept(translated);
        else current.cue = "";
    }

    private void fail(Session current, Request request, String text, Exception error) {
        if (!isActiveRequest(current, request)) return;
        String cue = current.readCue();
        boolean unavailable = current.provider instanceof FallbackSubtitleTranslation fallback ? !fallback.hasUsableProvider() : SubtitleTranslationServices.isPermanentFailure(error);
        if (unavailable && cue == null) {
            App.removeCallbacks(request.timeout);
            request.deferredFailure = error;
            return;
        }
        finishPending();
        if (unavailable && text.equals(cue)) stopOnFailure(error);
        else if (cue != null && !text.equals(cue)) current.cue = "";
    }

    private void stopOnFailure(Exception error) {
        cancel();
        Log.w(TAG, "Subtitle translation failed: " + error.getClass().getSimpleName());
        Notify.show(SubtitleTranslationServices.errorMessage(error));
    }

    private boolean isActiveRequest(Session current, Request request) {
        return session == current && pending == request && current.isCurrent.getAsBoolean();
    }

    private void cancelPending() {
        Request request = finishPending();
        if (request == null) return;
        request.cancel.cancel();
        request.task.cancel(true);
    }

    @Nullable
    private Request finishPending() {
        Request request = pending;
        pending = null;
        if (request != null) App.removeCallbacks(request.timeout);
        return request;
    }

    private static final class Session {
        private final SubtitleTranslationProvider provider;
        private final String language;
        private final BooleanSupplier isCurrent;
        private final Supplier<String> input;
        private final ToLongFunction<String> remainingCueMs;
        private final Consumer<String> output;
        private final Runnable onStopped;
        private final LruCache<String, String> cache = new LruCache<>(128);
        private String cue = "";

        Session(SubtitleTranslationProvider provider, String language, BooleanSupplier isCurrent, Supplier<String> input, ToLongFunction<String> remainingCueMs,
                Consumer<String> output, Runnable onStopped) {
            this.provider = provider;
            this.language = language;
            this.isCurrent = isCurrent;
            this.input = input;
            this.remainingCueMs = remainingCueMs;
            this.output = output;
            this.onStopped = onStopped;
        }

        @Nullable
        private String readCue() {
            String text = input.get();
            return text == null ? null : text.strip();
        }
    }

    private final class Request {
        private final TranslationCancellation cancel;
        private final Runnable timeout;
        private final FutureTask<Void> task;
        @Nullable private Exception deferredFailure;

        private Request(Session current, String text, long budgetMs) {
            this.cancel = new TranslationCancellation(budgetMs);
            this.timeout = () -> {
                if (pending == this) cancelPending();
            };
            this.task = new FutureTask<>(() -> translate(current, this, text), null);
        }

        private void start() {
            long remainingMs = cancel.remainingMillis();
            if (remainingMs == 0) {
                finishPending();
                return;
            }
            App.post(timeout, remainingMs);
            new Thread(task, "LiveSubtitleTranslation").start();
        }
    }
}
