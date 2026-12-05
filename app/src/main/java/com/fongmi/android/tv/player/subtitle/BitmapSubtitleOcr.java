package com.fongmi.android.tv.player.subtitle;

import android.graphics.Bitmap;
import android.net.Uri;

import androidx.media3.common.MimeTypes;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.SubtitleContent;
import androidx.media3.exoplayer.text.MatroskaSubtitleFileReader;

import com.github.catvod.runtime.OcrRuntime;
import com.github.catvod.utils.RuntimeModule;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;
import java.util.function.IntConsumer;

final class BitmapSubtitleOcr {

    private static final int MAX_CUES = 20_000;
    private static final long MAX_BITMAP_PIXELS = 8_294_400;

    private final OcrRuntime.Session recognizer;
    private final IntConsumer progress;
    private final TranslationCancellation cancellation;
    private final List<SubtitleContent.Entry> entries = new ArrayList<>();

    private BitmapSubtitleOcr(OcrRuntime.Session recognizer, TranslationCancellation cancellation, IntConsumer progress) {
        this.recognizer = recognizer;
        this.cancellation = cancellation;
        this.progress = progress;
    }

    static SubtitleContent load(Uri uri, SubtitleTranslation.EmbeddedSource source, OcrRuntime.Model model, String revision, TranslationCancellation cancellation, IntConsumer progress) throws IOException {
        cancellation.check();
        try (OcrRuntime.Session recognizer = open(model, revision)) {
            BitmapSubtitleOcr ocr = new BitmapSubtitleOcr(recognizer, cancellation, progress);
            switch (source.mimeType()) {
                case MimeTypes.APPLICATION_DVBSUBS -> MatroskaSubtitleFileReader.readDvb(uri, source.trackNumber(), ocr::addPresentation);
                case MimeTypes.APPLICATION_PGS -> MatroskaSubtitleFileReader.readPgs(uri, source.trackNumber(), ocr::addPresentation);
                default -> throw new IOException("Unsupported bitmap subtitle type");
            }
            return new SubtitleContent(ocr.entries, SubtitleContent.State.COMPLETE);
        } catch (LinkageError e) {
            throw new IOException("Unable to run subtitle OCR", e);
        }
    }

    static OcrRuntime.Session open(OcrRuntime.Model model, String revision) throws IOException {
        if (!model.isAvailable()) throw new IOException("OCR model is not available");
        return RuntimeModule.OCR.entry(OcrRuntime.class, revision).open(model);
    }

    private void addPresentation(List<Cue> cues, long startUs, long endUs) throws IOException {
        if (entries.size() == MAX_CUES) throw new IOException("Too many bitmap subtitles");
        StringJoiner text = new StringJoiner("\n");
        for (Cue cue : cues) if (cue.bitmap != null) text.add(recognize(cue.bitmap));
        if (text.length() == 0) throw new IOException("No subtitle text was recognized");
        entries.add(new SubtitleContent.Entry(startUs, endUs, text.toString(), false));
        progress.accept(entries.size());
    }

    private String recognize(Bitmap bitmap) throws IOException {
        cancellation.check();
        String text = recognize(recognizer, bitmap);
        cancellation.check();
        if (text.isEmpty()) throw new IOException("No subtitle text was recognized");
        return text;
    }

    static String recognize(OcrRuntime.Session recognizer, Bitmap bitmap) throws IOException {
        if ((long) bitmap.getWidth() * bitmap.getHeight() > MAX_BITMAP_PIXELS) throw new IOException("Subtitle bitmap is too large");
        return recognizer.recognize(bitmap);
    }
}
