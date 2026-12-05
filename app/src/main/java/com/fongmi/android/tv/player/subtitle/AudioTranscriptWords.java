package com.fongmi.android.tv.player.subtitle;

import static com.fongmi.android.tv.player.subtitle.SpeechAudioWindows.QUIET_MS;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.player.subtitle.AudioWindowTranslation.Caption;

import java.io.IOException;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class AudioTranscriptWords {

    record Word(long startMs, long endMs, String text) {

        boolean belongsTo(Caption segment) {
            long midpoint = startMs + (endMs - startMs) / 2;
            return midpoint >= segment.startMs() && midpoint < segment.endMs();
        }

        private boolean follows(@Nullable Word previous) {
            return previous == null || startMs >= previous.startMs() && endMs >= previous.endMs();
        }
    }

    private record MatchedWord(Word word, int textStart, int textEnd) {}

    static List<Caption> split(Caption segment, List<Word> words) {
        if (words.isEmpty()) return List.of(segment);
        List<MatchedWord> matched = matchWords(segment.text(), words);
        if (matched.isEmpty()) return List.of(segment);
        List<Caption> captions = makeCaptions(segment.text(), matched);
        return captions.isEmpty() ? List.of(segment) : captions;
    }

    static String textBefore(String text, List<Word> words, long endMs) throws IOException {
        List<MatchedWord> matched = matchWords(text, words);
        if (matched.isEmpty()) throw new IOException("Transcription text does not match word timestamps");
        MatchedWord previous = null;
        for (MatchedWord word : matched) {
            if (word.word().startMs() >= endMs) return previous == null ? "" : text.substring(0, pauseBoundary(text, previous, word)).stripTrailing();
            previous = word;
        }
        return text;
    }

    private static List<MatchedWord> matchWords(String text, List<Word> words) {
        List<MatchedWord> matched = new ArrayList<>(words.size());
        int offset = nextWordCharacter(text, 0);
        Word previous = null;
        for (Word word : words) {
            int wordStart = nextWordCharacter(word.text(), 0);
            if (wordStart == word.text().length()) continue;
            int end = matchWord(text, offset, word.text(), wordStart);
            if (end == -1 || !word.follows(previous)) return List.of();
            matched.add(new MatchedWord(word, offset, end));
            offset = nextWordCharacter(text, end);
            previous = word;
        }
        return offset == text.length() ? matched : List.of();
    }

    private static int matchWord(String text, int offset, String word, int wordStart) {
        int end = offset;
        int index = wordStart;
        while (index < word.length()) {
            int codePoint = word.codePointAt(index);
            int sourceIndex = nextWordCharacter(text, end);
            if (sourceIndex == text.length()) return -1;
            int source = text.codePointAt(sourceIndex);
            if (Character.toLowerCase(codePoint) != Character.toLowerCase(source)) return -1;
            end = sourceIndex + Character.charCount(source);
            index = nextWordCharacter(word, index + Character.charCount(codePoint));
        }
        return end;
    }

    private static int nextWordCharacter(String text, int offset) {
        while (offset < text.length()) {
            int codePoint = text.codePointAt(offset);
            int type = Character.getType(codePoint);
            if (Character.isLetterOrDigit(codePoint) || type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK) break;
            offset += Character.charCount(codePoint);
        }
        return offset;
    }

    private static List<Caption> makeCaptions(String text, List<MatchedWord> words) {
        List<Caption> captions = new ArrayList<>();
        BreakIterator sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
        sentences.setText(text);
        int sentenceEnd = sentences.next();
        int textStart = 0;
        MatchedWord previous = words.get(0);
        Word first = previous.word();
        for (int i = 1; i < words.size(); i++) {
            MatchedWord next = words.get(i);
            boolean sentenceBreak = sentenceEnd != BreakIterator.DONE && sentenceEnd <= next.textStart();
            if (sentenceBreak || next.word().startMs() - previous.word().endMs() >= QUIET_MS) {
                int textEnd = sentenceBreak ? sentenceEnd : pauseBoundary(text, previous, next);
                Caption caption = makeCaption(text, textStart, textEnd, first, previous.word());
                if (caption != null) {
                    captions.add(caption);
                    textStart = textEnd;
                    first = next.word();
                }
                while (sentenceEnd != BreakIterator.DONE && sentenceEnd <= next.textStart()) sentenceEnd = sentences.next();
            }
            previous = next;
        }
        Caption last = makeCaption(text, textStart, text.length(), first, previous.word());
        if (last == null) return List.of();
        captions.add(last);
        return captions;
    }

    private static int pauseBoundary(String text, MatchedWord previous, MatchedWord next) {
        int boundary = next.textStart();
        for (int index = boundary; index > previous.textEnd();) {
            int codePoint = text.codePointBefore(index);
            index -= Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) continue;
            int type = Character.getType(codePoint);
            if (type != Character.START_PUNCTUATION && type != Character.INITIAL_QUOTE_PUNCTUATION) break;
            boundary = index;
        }
        return boundary;
    }

    @Nullable
    private static Caption makeCaption(String text, int from, int to, Word first, Word last) {
        if (first.startMs() >= last.endMs()) return null;
        String caption = text.substring(from, to).strip();
        return caption.isEmpty() ? null : new Caption(first.startMs(), last.endMs(), caption);
    }
}
