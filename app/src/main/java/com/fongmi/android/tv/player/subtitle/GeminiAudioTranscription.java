package com.fongmi.android.tv.player.subtitle;

import com.fongmi.android.tv.player.subtitle.AudioTranscriptWords.Word;
import com.fongmi.android.tv.player.subtitle.AudioWindowTranslation.Caption;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;

final class GeminiAudioTranscription {

    private static final String URL = "https://generativelanguage.googleapis.com/v1beta/interactions";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Gson GSON = new Gson();

    private GeminiAudioTranscription() {
    }

    static Request request(String key, File audio, List<String> vocabulary) throws IOException {
        String type = audio.getName().endsWith(".wav") ? "audio/wav" : "audio/m4a";
        String data = Base64.getEncoder().encodeToString(Files.readAllBytes(audio.toPath()));
        Map<String, Object> transcription = new HashMap<>();
        transcription.put("mode", Map.of("type", "verbatim", "timestamp_granularities", List.of("word")));
        if (!vocabulary.isEmpty()) transcription.put("custom_vocabulary", vocabulary);
        Map<String, ?> body = Map.of("model", "gemini-transcribe-1", "input", List.of(Map.of("type", "audio", "data", data, "mime_type", type)),
                "generation_config", Map.of("transcription_config", transcription), "store", false);
        return new Request.Builder().url(URL).header("x-goog-api-key", key).post(RequestBody.create(GSON.toJson(body), JSON)).build();
    }

    static List<Caption> read(JsonObject response, long clipStartMs, long clipEndMs) throws IOException {
        if (!"completed".equals(text(response, "status"))) throw new IOException("Incomplete Gemini transcription");
        if (!response.has("steps")) return List.of();
        List<Caption> captions = new ArrayList<>();
        for (JsonElement item : array(response, "steps")) {
            JsonObject step = item.getAsJsonObject();
            if ("model_output".equals(text(step, "type"))) appendOutput(captions, step, clipStartMs, clipEndMs);
        }
        return captions;
    }

    private static void appendOutput(List<Caption> captions, JsonObject step, long clipStartMs, long clipEndMs) throws IOException {
        for (JsonElement item : array(step, "content")) {
            JsonObject part = item.getAsJsonObject();
            if ("text".equals(text(part, "type"))) captions.addAll(readText(part, clipStartMs, clipEndMs));
        }
    }

    private static List<Caption> readText(JsonObject part, long clipStartMs, long clipEndMs) throws IOException {
        String transcript = text(part, "text").strip();
        if (transcript.isEmpty()) return List.of();
        List<Word> words = readWords(array(part, "annotations"), clipStartMs);
        List<Word> clipped = clipWords(words, clipEndMs);
        if (clipped.isEmpty()) return List.of();
        if (clipped.size() != words.size()) transcript = AudioTranscriptWords.textBefore(transcript, words, clipEndMs);
        if (transcript.isEmpty()) return List.of();
        Caption segment = new Caption(clipped.get(0).startMs(), clipped.get(clipped.size() - 1).endMs(), transcript);
        return AudioTranscriptWords.split(segment, clipped);
    }

    private static List<Word> readWords(JsonArray annotations, long clipStartMs) throws IOException {
        List<Word> words = new ArrayList<>();
        long startMs = -1;
        long endMs = -1;
        for (JsonElement item : annotations) {
            JsonObject annotation = item.getAsJsonObject();
            if (!"word_info".equals(text(annotation, "type"))) continue;
            long start = offset(annotation, "start_offset");
            long end = offset(annotation, "end_offset");
            if (start < 0 || end < start || start < startMs || end < endMs) throw new IOException("Invalid Gemini word time range");
            words.add(new Word(clipStartMs + start, clipStartMs + end, text(annotation, "text")));
            startMs = start;
            endMs = end;
        }
        if (words.isEmpty()) throw new IOException("Missing Gemini word timestamps");
        return words;
    }

    private static List<Word> clipWords(List<Word> words, long endMs) {
        List<Word> clipped = new ArrayList<>(words.size());
        for (Word word : words) {
            if (word.startMs() >= endMs) break;
            clipped.add(word.endMs() <= endMs ? word : new Word(word.startMs(), endMs, word.text()));
        }
        return clipped;
    }

    private static long offset(JsonObject object, String name) {
        return Duration.parse("PT" + text(object, name)).toMillis();
    }

    private static String text(JsonObject object, String name) {
        JsonElement value = object.get(name);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static JsonArray array(JsonObject object, String name) throws IOException {
        JsonElement value = object.get(name);
        if (value == null || !value.isJsonArray()) throw new IOException("Invalid Gemini transcription " + name);
        return value.getAsJsonArray();
    }
}
