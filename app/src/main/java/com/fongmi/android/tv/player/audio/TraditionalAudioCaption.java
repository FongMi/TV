package com.fongmi.android.tv.player.audio;

import com.github.houbb.nlp.common.segment.impl.SimpleCommonSegment;
import com.github.houbb.opencc4j.core.impl.ZhConvertBootstrap;
import com.github.houbb.opencc4j.support.datamap.impl.DataMapTaiwan;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

final class TraditionalAudioCaption extends SimpleCommonSegment {

    private final Set<String> forwardPhrases;
    private final Set<String> reversePhrases;
    private final int longestPhrase;
    private final ZhConvertBootstrap converter;

    TraditionalAudioCaption() {
        DataMapTaiwan dictionary = new CaptionDictionary();
        forwardPhrases = dictionary.stPhrase().keySet();
        reversePhrases = dictionary.tsPhrase().keySet();
        longestPhrase = Stream.concat(forwardPhrases.stream(), reversePhrases.stream())
                .mapToInt(String::length).max().orElse(1);
        converter = ZhConvertBootstrap.newInstance().segment(this::segment).dataMap(dictionary).init();
        converter.toTraditional("字幕");
    }

    String convert(String input) {
        return converter.toTraditional(input);
    }

    String toSimplified(String input) {
        return converter.toSimple(input);
    }

    @Override
    protected List<String> getChineseSegments(String input) {
        List<String> segments = new ArrayList<>();
        for (int start = 0; start < input.length(); ) {
            int end = phraseEnd(input, start);
            segments.add(input.substring(start, end));
            start = end;
        }
        return segments;
    }

    private int phraseEnd(String input, int start) {
        int limit = Math.min(input.length(), start + longestPhrase);
        for (int end = limit; end > start + 1; end--) {
            String phrase = input.substring(start, end);
            if (forwardPhrases.contains(phrase) || reversePhrases.contains(phrase)) return end;
        }
        return start + 1;
    }

    private static final class CaptionDictionary extends DataMapTaiwan {

        private final Map<String, List<String>> phrases = new HashMap<>();

        CaptionDictionary() {
            addPhrases("STPhrases.txt");
            addPhrases("TWPhrases.txt");
        }

        @Override
        public Map<String, List<String>> stPhrase() {
            return phrases;
        }

        private void addPhrases(String file) {
            InputStream stream = DataMapTaiwan.class.getResourceAsStream("/data/dictionary/" + file);
            if (stream == null) throw new IllegalStateException("Missing OpenCC dictionary " + file);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) addPhrase(line);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private void addPhrase(String line) {
            int keyEnd = wordEnd(line, 0);
            if (keyEnd == 0 || keyEnd == line.length()) return;
            int start = keyEnd + 1;
            while (start < line.length() && line.charAt(start) <= ' ') start++;
            int end = wordEnd(line, start);
            if (end > start) phrases.put(line.substring(0, keyEnd), List.of(line.substring(start, end)));
        }

        private static int wordEnd(String line, int index) {
            while (index < line.length() && line.charAt(index) > ' ') index++;
            return index;
        }
    }
}
