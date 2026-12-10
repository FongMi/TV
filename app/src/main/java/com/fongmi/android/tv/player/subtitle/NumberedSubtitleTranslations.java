package com.fongmi.android.tv.player.subtitle;

import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;

final class NumberedSubtitleTranslations {

    private NumberedSubtitleTranslations() {
    }

    static JsonObject segments(List<String> texts) {
        JsonObject segments = new JsonObject();
        for (int i = 0; i < texts.size(); i++) segments.addProperty(Integer.toString(i + 1), texts.get(i));
        return segments;
    }

    static List<String> read(JsonReader reply, int count, @Nullable BiConsumer<Integer, String> progress) throws IOException {
        String[] translated = new String[count];
        int parsed = 0;
        int published = 0;
        try {
            reply.beginObject();
            while (reply.hasNext()) {
                int index = captionIndex(reply.nextName(), count);
                if (translated[index] != null) throw new IOException("Timed caption IDs changed");
                if (reply.peek() != JsonToken.STRING) throw new IOException("Missing timed caption translation");
                String text = reply.nextString().strip();
                if (text.isEmpty()) throw new IOException("Missing timed caption translation");
                translated[index] = text;
                parsed++;
                if (progress != null) published = publishReadyTranslations(translated, published, progress);
            }
            reply.endObject();
            if (parsed != count || reply.peek() != JsonToken.END_DOCUMENT) throw new IOException("Timed caption IDs changed");
            return List.of(translated);
        } catch (IllegalStateException | NumberFormatException error) {
            throw new IOException("Invalid timed translation response", error);
        }
    }

    private static int publishReadyTranslations(String[] translated, int index, BiConsumer<Integer, String> progress) {
        while (index < translated.length && translated[index] != null) {
            progress.accept(index, translated[index]);
            index++;
        }
        return index;
    }

    private static int captionIndex(String id, int count) throws IOException {
        int number = Integer.parseInt(id);
        if (number < 1 || number > count || !id.equals(Integer.toString(number))) throw new IOException("Timed caption IDs changed");
        return number - 1;
    }
}
