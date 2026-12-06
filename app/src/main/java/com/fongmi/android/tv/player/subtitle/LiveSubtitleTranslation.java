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

public final class LiveSubtitleTranslation {

    private static final long SAMPLE_INTERVAL_MS = 150;
    private static final String TAG = "TV-LiveSubtitleTranslation";

    private final SubtitleTranslationServices.Resolver service;
    private final Runnable sampler = this::sample;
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
        App.removeCallbacks(sampler);
        clearCue();
        Session next = new Session(provider, language, current.isCurrent, current.input, current.output, current.onStopped, current.pollInput);
        session = next;
        readInput(next);
        return true;
    }

    public boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onReady, Runnable onStopped) {
        return start(language, isCurrent, input, output, onReady, onStopped, true);
    }

    public boolean startObserved(String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onReady, Runnable onStopped) {
        return start(language, isCurrent, input, output, onReady, onStopped, false);
    }

    private boolean start(String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onReady, Runnable onStopped, boolean pollInput) {
        SubtitleTranslationProvider provider = resolveProvider();
        if (provider == null) return false;
        cancel();
        Session next = new Session(provider, language, isCurrent, input, output, onStopped, pollInput);
        session = next;
        onReady.run();
        readInput(next);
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

    private void readInput(Session current) {
        if (session != current) return;
        if (current.pollInput) sample();
        else onInputChanged();
    }

    public void cancelIfStale() {
        if (session != null && !session.isCurrent.getAsBoolean()) cancel();
    }

    public void clearCue() {
        cancelPending();
        if (session != null) {
            session.cue = "";
            session.output.accept("");
        }
    }

    public void cancel() {
        App.removeCallbacks(sampler);
        Session previous = session;
        clearCue();
        session = null;
        if (previous != null) previous.onStopped.run();
    }

    private void sample() {
        Session current = session;
        onInputChanged();
        if (current != null && session == current) App.post(sampler, SAMPLE_INTERVAL_MS);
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
        current.output.accept(cached == null ? "" : cached);
        if (cached != null) return;
        Request request = new Request();
        request.task = new FutureTask<>(() -> translate(current, request, text), null);
        pending = request;
        new Thread(request.task, "LiveSubtitleTranslation").start();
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
        pending = null;
        current.cache.put(text, translated);
        if (text.equals(current.readCue())) current.output.accept(translated);
        else current.cue = "";
    }

    private void fail(Session current, Request request, String text, Exception error) {
        if (!isActiveRequest(current, request)) return;
        String cue = current.readCue();
        if (cue == null) {
            request.deferredFailure = error;
        } else if (text.equals(cue)) {
            stopOnFailure(error);
        } else {
            pending = null;
            current.cue = "";
        }
    }

    private void stopOnFailure(Exception error) {
        pending = null;
        cancel();
        Log.w(TAG, "Subtitle translation failed: " + error.getClass().getSimpleName());
        Notify.show(SubtitleTranslationServices.errorMessage(error));
    }

    private boolean isActiveRequest(Session current, Request request) {
        return session == current && pending == request && current.isCurrent.getAsBoolean();
    }

    private void cancelPending() {
        if (pending == null) return;
        pending.cancel.cancel();
        pending.task.cancel(true);
        pending = null;
    }

    private static final class Session {
        private final SubtitleTranslationProvider provider;
        private final String language;
        private final BooleanSupplier isCurrent;
        private final Supplier<String> input;
        private final Consumer<String> output;
        private final Runnable onStopped;
        private final boolean pollInput;
        private final LruCache<String, String> cache = new LruCache<>(128);
        private String cue = "";

        Session(SubtitleTranslationProvider provider, String language, BooleanSupplier isCurrent, Supplier<String> input, Consumer<String> output, Runnable onStopped, boolean pollInput) {
            this.provider = provider;
            this.language = language;
            this.isCurrent = isCurrent;
            this.input = input;
            this.output = output;
            this.onStopped = onStopped;
            this.pollInput = pollInput;
        }

        @Nullable
        private String readCue() {
            String text = input.get();
            return text == null ? null : text.strip();
        }
    }

    private static final class Request {
        private final TranslationCancellation cancel = new TranslationCancellation();
        private FutureTask<Void> task;
        @Nullable private Exception deferredFailure;
    }
}
