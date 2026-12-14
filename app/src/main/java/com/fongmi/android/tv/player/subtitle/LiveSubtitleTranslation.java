package com.fongmi.android.tv.player.subtitle;

import android.util.Log;
import android.util.LruCache;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.utils.Notify;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

public final class LiveSubtitleTranslation {

    private static final String TAG = "TV-LiveSubtitleTranslation";
    private static final long MAX_CUE_REQUEST_MS = 2_500;
    public static final int PREFETCH_CUE_COUNT = 2;
    public static final long PREFETCH_WINDOW_MS = PREFETCH_CUE_COUNT * MAX_CUE_REQUEST_MS;
    private static final int MAX_CONTEXT_LENGTH = 400;
    private static final Cue EMPTY_CUE = new Cue("");

    private final SubtitleTranslationServices.Resolver service;
    @Nullable private Session session;
    @Nullable private Request pending;

    public record Cue(String text, String previous) {

        public Cue(String text) {
            this(text, "");
        }

        public Cue {
            text = text.strip();
            previous = previous.strip();
            if (previous.length() > MAX_CONTEXT_LENGTH) previous = "";
        }
    }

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

    public boolean usesDialogueContext() {
        return session != null && session.useContext;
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
        session = new Session(provider, language, current.isCurrent, current.input, current.remainingCueMs, current.context, current.output, current.onStopped);
        onInputChanged();
        return true;
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onReady, Runnable onStopped) {
        return start(language, isCurrent, input, text -> Long.MAX_VALUE, output, onReady, onStopped);
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, ToLongFunction<String> remainingCueMs,
                         Consumer<String> output, Runnable onReady, Runnable onStopped) {
        return start(language, isCurrent, input, remainingCueMs, Cue::new, output, onReady, onStopped);
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, ToLongFunction<String> remainingCueMs,
                         Function<String, Cue> context, Consumer<String> output, Runnable onReady, Runnable onStopped) {
        SubtitleTranslationProvider provider = resolveProvider();
        if (provider == null) return false;
        cancel();
        session = new Session(provider, language, isCurrent, input, remainingCueMs, context, output, onStopped);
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
        cancelPending(false);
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
        Cue cue = current.readCue();
        if (cue == null) return;
        if (!cue.equals(current.cue)) request(current, cue);
        else if (pending != null && pending.deferredFailure != null) stopOnFailure(pending.deferredFailure);
    }

    public void prefetch(Supplier<List<Cue>> upcoming) {
        cancelIfStale();
        Session current = session;
        if (current == null || pending != null || current.input.get() == null) return;
        List<Cue> cues = upcoming.get();
        current.failedPrefetches.retainAll(cues);
        for (Cue cue : cues) {
            if (cue.text().isEmpty() || cue.equals(current.cue) || current.failedPrefetches.contains(cue) || current.cache.get(cue) != null) continue;
            pending = new Request(current, cue, PREFETCH_WINDOW_MS, upcoming);
            pending.start();
            return;
        }
    }

    public void cancelPrefetch() {
        if (session != null) session.failedPrefetches.clear();
        if (pending != null && pending.upcoming != null) cancelPending(false);
    }

    private void request(Session current, Cue cue) {
        current.cue = cue;
        String text = cue.text();
        String cached = text.isEmpty() ? "" : current.cache.get(cue);
        if (reusePrefetch(current, cue, cached)) return;
        cancelPending(false);
        if (cached != null) {
            current.output.accept(cached);
            return;
        }
        long budgetMs = current.requestBudgetMs(text);
        Request request = budgetMs > 0 ? new Request(current, cue, budgetMs, null) : null;
        pending = request;
        current.output.accept(text);
        if (request != null && isActiveRequest(current, request)) request.start();
    }

    private boolean reusePrefetch(Session current, Cue cue, @Nullable String cached) {
        if (pending == null || pending.upcoming == null) return false;
        if (cached != null) {
            current.output.accept(cached);
        } else if (pending.cue.equals(cue)) {
            pending.promote(current.requestBudgetMs(cue.text()));
            current.output.accept(cue.text());
        } else {
            return false;
        }
        return true;
    }

    private void translate(Session current, Request request) {
        try {
            Cue cue = request.cue;
            String result = cue.previous().isEmpty() ? current.provider.translate(cue.text(), current.language, request.cancel)
                    : current.provider.translateSegments(List.of(cue.text()), current.language, List.of(cue.previous()), request.cancel).get(0);
            App.post(() -> publish(current, request, result));
        } catch (IOException | RuntimeException e) {
            App.post(() -> fail(current, request, e));
        }
    }

    private void publish(Session current, Request request, String translated) {
        if (!isActiveRequest(current, request)) return;
        finishPending();
        if (request.cancel.remainingMillis() == 0) {
            request.recordPrefetchFailure(current);
            return;
        }
        current.cache.put(request.cue, translated);
        if (request.upcoming != null) {
            prefetch(request.upcoming);
            return;
        }
        if (request.cue.equals(current.readCue())) current.output.accept(translated);
        else current.cue = EMPTY_CUE;
    }

    private void fail(Session current, Request request, Exception error) {
        if (!isActiveRequest(current, request)) return;
        if (request.upcoming != null) {
            request.recordPrefetchFailure(current);
            finishPending();
            return;
        }
        Cue cue = current.readCue();
        boolean unavailable = current.provider instanceof FallbackSubtitleTranslation fallback ? !fallback.hasUsableProvider() : SubtitleTranslationServices.isPermanentFailure(error);
        if (unavailable && cue == null) {
            App.removeCallbacks(request.timeout);
            request.deferredFailure = error;
            return;
        }
        finishPending();
        if (unavailable && request.cue.equals(cue)) stopOnFailure(error);
        else if (cue != null && !request.cue.equals(cue)) current.cue = EMPTY_CUE;
    }

    private void stopOnFailure(Exception error) {
        cancel();
        Log.w(TAG, "Subtitle translation failed: " + error.getClass().getSimpleName());
        Notify.show(SubtitleTranslationServices.errorMessage(error));
    }

    private boolean isActiveRequest(Session current, Request request) {
        return session == current && pending == request && current.isCurrent.getAsBoolean();
    }

    private void cancelPending(boolean timedOut) {
        Request request = finishPending();
        if (request == null) return;
        request.cancel.cancel(timedOut);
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
        private final Function<String, Cue> context;
        private final boolean useContext;
        private final Consumer<String> output;
        private final Runnable onStopped;
        private final LruCache<Cue, String> cache = new LruCache<>(128);
        private final Set<Cue> failedPrefetches = new HashSet<>();
        private Cue cue = EMPTY_CUE;

        Session(SubtitleTranslationProvider provider, String language, BooleanSupplier isCurrent, Supplier<String> input, ToLongFunction<String> remainingCueMs,
                Function<String, Cue> context, Consumer<String> output, Runnable onStopped) {
            this.provider = provider;
            this.language = language;
            this.isCurrent = isCurrent;
            this.input = input;
            this.remainingCueMs = remainingCueMs;
            this.context = context;
            this.useContext = provider.supportsDialogueContext();
            this.output = output;
            this.onStopped = onStopped;
        }

        private long requestBudgetMs(String text) {
            return Math.min(MAX_CUE_REQUEST_MS, remainingCueMs.applyAsLong(text));
        }

        @Nullable
        private Cue readCue() {
            String text = input.get();
            if (text == null) return null;
            text = text.strip();
            if (text.isEmpty()) return EMPTY_CUE;
            return useContext ? context.apply(text) : new Cue(text);
        }
    }

    private final class Request {
        private final Cue cue;
        private final TranslationCancellation cancel;
        private final Runnable timeout;
        private final FutureTask<Void> task;
        @Nullable private Exception deferredFailure;
        @Nullable private Supplier<List<Cue>> upcoming;

        private Request(Session current, Cue cue, long budgetMs, @Nullable Supplier<List<Cue>> upcoming) {
            this.cue = cue;
            this.upcoming = upcoming;
            this.cancel = new TranslationCancellation(budgetMs);
            this.timeout = () -> {
                if (pending != this) return;
                recordPrefetchFailure(current);
                cancelPending(true);
            };
            this.task = new FutureTask<>(() -> translate(current, this), null);
        }

        private void promote(long budgetMs) {
            upcoming = null;
            if (budgetMs <= 0) {
                cancelPending(true);
            } else if (budgetMs < cancel.remainingMillis()) {
                App.removeCallbacks(timeout);
                App.post(timeout, budgetMs);
            }
        }

        private void recordPrefetchFailure(Session current) {
            if (upcoming != null) current.failedPrefetches.add(cue);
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
