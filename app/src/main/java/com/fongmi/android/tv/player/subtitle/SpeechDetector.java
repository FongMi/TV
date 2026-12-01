package com.fongmi.android.tv.player.subtitle;

import com.github.catvod.runtime.SileroRuntime;
import com.github.catvod.utils.RuntimeModule;
import com.github.catvod.utils.Task;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

final class SpeechDetector implements SpeechAudioWindows.Scorer {

    private final FutureTask<SileroRuntime.Session> session = new FutureTask<>(SpeechDetector::open);

    void start() {
        Task.executor().execute(session);
    }

    @Override
    public float score(float[] samples) throws IOException {
        try {
            return session.get().score(samples);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Speech model loading interrupted", error);
        } catch (ExecutionException error) {
            throw new IOException("Speech model loading failed", error.getCause());
        }
    }

    void close() {
        session.cancel(false);
    }

    private static SileroRuntime.Session open() throws IOException {
        RuntimeModule module = RuntimeModule.SILERO;
        return module.entry(SileroRuntime.class, module.requireRevision()).open();
    }
}
