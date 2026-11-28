package com.fongmi.android.tv.player.subtitle;

import static java.util.concurrent.TimeUnit.MICROSECONDS;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

import androidx.media3.common.text.SubtitleContent;

import java.io.IOException;
import java.io.Writer;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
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
        output.write("WEBVTT\n\n");
        for (SubtitleContent.Entry entry : source.entries) {
            cancellation.check();
            String text = translations.get(entry.text.strip());
            if (text != null) writeCue(output, entry, text);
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
        for (String text : unique) {
            cancellation.check();
            translations.put(text, provider.translate(text, language, cancellation));
            progress.update(translations.size(), unique.size());
        }
        return translations;
    }

    private static void writeCue(Writer output, SubtitleContent.Entry entry, String text) throws IOException {
        long startMs = MICROSECONDS.toMillis(entry.startTimeUs);
        long endMs = Math.max(startMs + 1, MICROSECONDS.toMillis(entry.endTimeUs));
        output.write(timestamp(startMs) + " --> " + timestamp(endMs) + "\n");
        for (String line : text.split("\\R")) if (!line.isBlank()) output.write(line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "\n");
        output.write("\n");
    }

    private static String timestamp(long timeMs) {
        long hours = MILLISECONDS.toHours(timeMs);
        long minutes = MILLISECONDS.toMinutes(timeMs) % 60;
        long seconds = MILLISECONDS.toSeconds(timeMs) % 60;
        long millis = timeMs % 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis);
    }
}
