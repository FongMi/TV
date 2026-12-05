package com.fongmi.android.tv.player.subtitle;

import android.util.Log;

import androidx.annotation.Nullable;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;

import com.fongmi.android.tv.App;
import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
import java.util.StringJoiner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class LiveBitmapSubtitleOcr implements AutoCloseable {

    private final ExecutorService worker;
    private final RecognizerFactory recognizerFactory;
    private final Runnable onTextChanged;
    private final Consumer<Exception> onError;
    private CueGroup current = CueGroup.EMPTY_TIME_ZERO;
    private long cueRevision;
    private String text = "";
    private boolean recognizing;
    private boolean closed;
    @Nullable private OcrRuntime.Session recognizer;

    public LiveBitmapSubtitleOcr(OcrRuntime.Model model, Runnable onTextChanged, Consumer<Exception> onError) {
        this(() -> BitmapSubtitleOcr.open(model, RuntimeModule.OCR.requireRevision()), Executors.newSingleThreadExecutor(), onTextChanged, onError);
    }

    LiveBitmapSubtitleOcr(RecognizerFactory recognizerFactory, ExecutorService worker, Runnable onTextChanged, Consumer<Exception> onError) {
        this.recognizerFactory = recognizerFactory;
        this.worker = worker;
        this.onTextChanged = onTextChanged;
        this.onError = onError;
    }

    public String getText() {
        return text;
    }

    public void onCues(CueGroup cues) {
        if (closed || current == cues) return;
        current = cues;
        cueRevision++;
        text = "";
        onTextChanged.run();
        recognizeCurrentCues();
    }

    public void clear() {
        onCues(CueGroup.EMPTY_TIME_ZERO);
    }

    private void recognizeCurrentCues() {
        if (closed || recognizing || current.cues.stream().noneMatch(cue -> cue.bitmap != null)) return;
        CueGroup source = current;
        long revision = cueRevision;
        recognizing = true;
        worker.execute(() -> recognize(source, revision));
    }

    private void recognize(CueGroup source, long revision) {
        try {
            if (recognizer == null) recognizer = recognizerFactory.open();
            String recognized = recognizeBitmaps(source);
            App.post(() -> onRecognized(revision, recognized));
        } catch (IOException | RuntimeException e) {
            reportRecognitionFailure(revision, e);
        } catch (LinkageError e) {
            reportRecognitionFailure(revision, new IOException("Unable to run subtitle OCR", e));
        }
    }

    private void reportRecognitionFailure(long revision, Exception error) {
        boolean initializationFailed = recognizer == null;
        App.post(() -> onRecognitionFailed(revision, error, initializationFailed));
    }

    private String recognizeBitmaps(CueGroup source) throws IOException {
        StringJoiner recognized = new StringJoiner("\n");
        for (Cue cue : source.cues) {
            if (cue.bitmap == null) continue;
            String line = BitmapSubtitleOcr.recognize(recognizer, cue.bitmap);
            if (!line.isEmpty()) recognized.add(line);
        }
        return recognized.toString();
    }

    private void onRecognized(long revision, String recognized) {
        if (closed) return;
        recognizing = false;
        if (cueRevision != revision) {
            recognizeCurrentCues();
        } else {
            text = recognized;
            onTextChanged.run();
        }
    }

    private void onRecognitionFailed(long revision, Exception error, boolean initializationFailed) {
        if (closed) return;
        recognizing = false;
        if (cueRevision != revision && !initializationFailed) {
            recognizeCurrentCues();
            return;
        }
        Log.w("TV-LiveSubtitleOcr", "Subtitle recognition failed", error);
        onError.accept(error);
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        current = CueGroup.EMPTY_TIME_ZERO;
        worker.execute(this::closeRecognizer);
        worker.shutdown();
    }

    private void closeRecognizer() {
        if (recognizer == null) return;
        try {
            recognizer.close();
        } catch (IOException e) {
            Log.w("TV-LiveSubtitleOcr", "Closing subtitle recognizer failed", e);
        }
    }

    interface RecognizerFactory {

        OcrRuntime.Session open() throws IOException;
    }
}
