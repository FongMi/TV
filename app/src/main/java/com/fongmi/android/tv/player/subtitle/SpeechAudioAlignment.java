package com.fongmi.android.tv.player.subtitle;

import static com.fongmi.android.tv.player.subtitle.SpeechAudioWindows.FRAME_SAMPLES;
import static com.fongmi.android.tv.player.subtitle.SpeechAudioWindows.QUIET_MS;
import static com.fongmi.android.tv.player.subtitle.SpeechAudioWindows.SAMPLES_PER_MS;
import static com.fongmi.android.tv.player.subtitle.SpeechAudioWindows.SPEECH_END_PROBABILITY;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

final class SpeechAudioAlignment {

    private static final int FRAME_MS = FRAME_SAMPLES / SAMPLES_PER_MS;
    private static final long MIN_SPEECH_MS = 3L * FRAME_MS;
    private static final float CONFIRMED_QUIET_PROBABILITY = 0.10f;

    private final long clipStartMs;
    private final long analyzedEndMs;
    private final List<Span> speech;
    private final List<Span> quiet;

    private SpeechAudioAlignment(long clipStartMs, long analyzedEndMs, List<Span> speech, List<Span> quiet) {
        this.clipStartMs = clipStartMs;
        this.analyzedEndMs = analyzedEndMs;
        this.speech = speech;
        this.quiet = quiet;
    }

    static SpeechAudioAlignment from(long originMs, float[] probabilities, int clipStartSample, int clipEndSample) {
        int firstFrame = clipStartSample / FRAME_SAMPLES;
        int frameLimit = clipEndSample / FRAME_SAMPLES;
        List<Span> speech = new ArrayList<>();
        List<Span> quiet = new ArrayList<>();
        int speechStart = firstFrame;
        int quietStart = firstFrame;
        for (int frame = firstFrame; frame < frameLimit; frame++) {
            float probability = probabilities[frame];
            boolean hasSpeech = probability >= SPEECH_END_PROBABILITY;
            boolean isQuiet = isConfirmedQuiet(probability);
            if (!hasSpeech) {
                addSpan(speech, originMs, speechStart, frame, MIN_SPEECH_MS);
                speechStart = frame + 1;
            }
            if (!isQuiet) {
                addSpan(quiet, originMs, quietStart, frame, QUIET_MS);
                quietStart = frame + 1;
            }
        }
        addSpan(speech, originMs, speechStart, frameLimit, MIN_SPEECH_MS);
        addSpan(quiet, originMs, quietStart, frameLimit, QUIET_MS);
        return new SpeechAudioAlignment(originMs + clipStartSample / SAMPLES_PER_MS, originMs + (long) frameLimit * FRAME_MS, List.copyOf(speech), List.copyOf(quiet));
    }

    static boolean isConfirmedQuiet(float probability) {
        return probability <= CONFIRMED_QUIET_PROBABILITY;
    }

    SpeechAudioAlignment withClipStart(long startMs) {
        List<Span> remainingSpeech = speech.stream().filter(span -> span.endMs() > startMs)
                .map(span -> new Span(Math.max(startMs, span.startMs()), span.endMs())).toList();
        return new SpeechAudioAlignment(startMs, analyzedEndMs, remainingSpeech, quiet);
    }

    long lastSpeechEndMs() {
        return speech.isEmpty() ? clipStartMs : speech.get(speech.size() - 1).endMs();
    }

    List<Span> speechSegments() {
        List<Span> result = new ArrayList<>();
        for (Span span : speech) {
            int last = result.size() - 1;
            Span previous = last < 0 ? null : result.get(last);
            if (previous == null || span.startMs() - previous.endMs() >= QUIET_MS) result.add(span);
            else result.set(last, new Span(previous.startMs(), span.endMs()));
        }
        return result;
    }

    private static void addSpan(List<Span> spans, long originMs, int start, int end, long minimumMs) {
        if ((long) (end - start) * FRAME_MS >= minimumMs) spans.add(new Span(originMs + (long) start * FRAME_MS, originMs + (long) end * FRAME_MS));
    }

    @Nullable
    AudioWindowTranslation.Caption align(AudioWindowTranslation.Caption caption, boolean uncertain) {
        if (quiet.stream().anyMatch(span -> span.startMs() <= caption.startMs() && span.endMs() >= caption.endMs())) return null;
        long requiredSpeechMs = Math.min(caption.endMs() - caption.startMs(), MIN_SPEECH_MS);
        Span first = null;
        long lastSpeechEndMs = caption.startMs();
        boolean enoughSpeech = !uncertain;
        for (Span span : speech) {
            if (span.endMs() <= caption.startMs()) continue;
            if (span.startMs() >= caption.endMs()) break;
            if (first == null) first = span;
            if (!enoughSpeech) enoughSpeech = overlapMs(caption, span) >= requiredSpeechMs;
            lastSpeechEndMs = span.endMs();
        }
        if (!enoughSpeech) return null;
        if (first == null) return caption;
        return trimSilence(caption, first.startMs(), lastSpeechEndMs);
    }

    private AudioWindowTranslation.Caption trimSilence(AudioWindowTranslation.Caption caption, long firstSpeechStartMs, long lastSpeechEndMs) {
        long startMs = caption.startMs();
        if (startMs == clipStartMs || firstSpeechStartMs - startMs >= QUIET_MS) startMs = Math.max(startMs, firstSpeechStartMs - FRAME_MS);
        long quietEndMs = lastSpeechEndMs + QUIET_MS;
        long endMs = quietEndMs <= analyzedEndMs ? Math.min(caption.endMs(), quietEndMs) : caption.endMs();
        if (startMs == caption.startMs() && endMs == caption.endMs()) return caption;
        return new AudioWindowTranslation.Caption(startMs, endMs, caption.text());
    }

    private static long overlapMs(AudioWindowTranslation.Caption caption, Span span) {
        return Math.min(span.endMs(), caption.endMs()) - Math.max(span.startMs(), caption.startMs());
    }

    record Span(long startMs, long endMs) {}
}
