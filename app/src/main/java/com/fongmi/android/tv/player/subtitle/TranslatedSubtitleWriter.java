package com.fongmi.android.tv.player.subtitle;

import androidx.media3.common.text.SubtitleContent;
import androidx.media3.common.text.WebvttWriter;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class TranslatedSubtitleWriter {

    interface Progress {

        void update(int completed, int total);
    }

    static void write(SubtitleContent source, Writer output, String language, SubtitleTranslationProvider provider, TranslationCancellation cancellation, Progress progress) throws IOException {
        if (source.state != SubtitleContent.State.COMPLETE || source.entries.isEmpty()) throw new IOException("No complete subtitle source");
        Set<String> unique = collectTexts(source, cancellation);
        Map<String, String> translations = translate(unique, language, provider, cancellation, progress);
        WebvttWriter writer = new WebvttWriter(output);
        for (SubtitleContent.Entry entry : source.entries) {
            cancellation.check();
            String text = translations.get(entry.text.strip());
            if (text != null) writer.writeCue(entry.startTimeUs, entry.endTimeUs, text);
        }
    }

    private static Set<String> collectTexts(SubtitleContent source, TranslationCancellation cancellation) throws IOException {
        Set<String> unique = new LinkedHashSet<>();
        for (SubtitleContent.Entry entry : source.entries) {
            cancellation.check();
            if (entry.image || entry.startTimeUs < 0 || entry.endTimeUs <= entry.startTimeUs) throw new IOException("Invalid text cue timing");
            if (!entry.text.isBlank()) unique.add(entry.text.strip());
        }
        if (unique.isEmpty()) throw new IOException("No subtitle text");
        return unique;
    }

    static Map<String, String> translate(Set<String> unique, String language, SubtitleTranslationProvider provider, TranslationCancellation cancellation, Progress progress) throws IOException {
        Map<String, String> translations = new HashMap<>();
        progress.update(0, unique.size());
        List<String> texts = new ArrayList<>(unique);
        for (int start = 0; start < texts.size();) {
            int end = Math.min(start + provider.batchSize(), texts.size());
            translateBatch(texts.subList(start, end), language, provider, cancellation, translations);
            progress.update(end, texts.size());
            start = end;
        }
        return translations;
    }

    private static void translateBatch(List<String> batch, String language, SubtitleTranslationProvider provider, TranslationCancellation cancellation, Map<String, String> translations) throws IOException {
        cancellation.check();
        List<String> results = provider.translateSegments(batch, language, List.of(), cancellation);
        if (results.size() != batch.size()) throw new IOException("Incomplete subtitle translation");
        for (int index = 0; index < batch.size(); index++) translations.put(batch.get(index), results.get(index));
    }
}
