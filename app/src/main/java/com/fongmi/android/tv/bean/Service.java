package com.fongmi.android.tv.bean;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;

import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Service {

    public static final Service EMPTY = new Service();

    @SerializedName("subtitle")
    @JsonAdapter(SubtitleTokensAdapter.class)
    private Map<String, String> subtitleTokens;
    @SerializedName("translation")
    @JsonAdapter(TranslationAdapter.class)
    private Translation translation;

    public static Service objectFrom(@Nullable JsonElement element) {
        if (element == null || !element.isJsonObject()) return EMPTY;
        return App.gson().fromJson(element, Service.class);
    }

    public String getSubtitleToken(String name) {
        return subtitleTokens == null ? "" : subtitleTokens.getOrDefault(name, "");
    }

    public Group getSubtitleTranslation() {
        return translation == null ? Group.EMPTY : translation.subtitle;
    }

    public Group getAudioTranslation() {
        return translation == null ? Group.EMPTY : translation.audio;
    }

    public static final class Group {

        private static final Group EMPTY = new Group("", List.of(), Map.of());

        private final String targetLanguage;
        private final List<String> priority;
        private final Map<String, Provider> providers;

        private Group(String targetLanguage, List<String> priority, Map<String, Provider> providers) {
            this.targetLanguage = targetLanguage;
            this.priority = priority;
            this.providers = providers;
        }

        public String getTargetLanguage() {
            return targetLanguage;
        }

        public List<String> getPriority() {
            return priority;
        }

        public Provider getProvider(String name) {
            return providers.getOrDefault(name, Provider.EMPTY);
        }
    }

    public static final class Provider {

        private static final Provider EMPTY = new Provider();

        @SerializedName("key")
        private JsonElement key;
        @SerializedName("endpoint")
        private JsonElement endpoint;
        @SerializedName("accountId")
        private JsonElement accountId;
        @SerializedName("model")
        private JsonElement model;
        @SerializedName("customVocabulary")
        private JsonElement customVocabulary;

        public String getKey() {
            return string(key);
        }

        public String getEndpoint() {
            return string(endpoint);
        }

        public String getAccountId() {
            return string(accountId);
        }

        public String getModel() {
            return string(model);
        }

        public List<String> getCustomVocabulary() {
            if (customVocabulary == null || !customVocabulary.isJsonArray()) return List.of();
            return customVocabulary.getAsJsonArray().asList().stream().map(Service::string).filter(term -> !term.isEmpty()).distinct().limit(1_000).toList();
        }
    }

    private static final class SubtitleTokensAdapter implements JsonDeserializer<Map<String, String>> {

        @Override
        public Map<String, String> deserialize(JsonElement element, Type type, JsonDeserializationContext context) {
            if (!element.isJsonObject()) return Map.of();
            Map<String, String> tokens = new HashMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) addToken(tokens, entry);
            return Map.copyOf(tokens);
        }

        private void addToken(Map<String, String> tokens, Map.Entry<String, JsonElement> entry) {
            String token = string(entry.getValue());
            if (!token.isEmpty()) tokens.put(entry.getKey().toUpperCase(Locale.ROOT), token);
        }
    }

    private static final class TranslationAdapter implements JsonDeserializer<Translation> {

        @Override
        @Nullable
        public Translation deserialize(JsonElement element, Type type, JsonDeserializationContext context) {
            if (!element.isJsonObject()) return null;
            JsonObject groups = element.getAsJsonObject();
            return new Translation(readGroup(groups.get("subtitle"), context), readGroup(groups.get("audio"), context));
        }

        private Group readGroup(@Nullable JsonElement element, JsonDeserializationContext context) {
            if (element == null || !element.isJsonObject()) return Group.EMPTY;
            JsonObject fields = element.getAsJsonObject();
            String language = string(fields.get("targetLanguage"));
            List<String> priority = readPriority(fields.get("priority"));
            return new Group(language, priority, readProviders(fields, context));
        }

        private List<String> readPriority(@Nullable JsonElement element) {
            if (element == null || !element.isJsonArray()) return List.of();
            return element.getAsJsonArray().asList().stream().map(Service::string).map(name -> name.toUpperCase(Locale.ROOT)).filter(name -> !name.isEmpty()).toList();
        }

        private Map<String, Provider> readProviders(JsonObject fields, JsonDeserializationContext context) {
            Map<String, Provider> providers = new HashMap<>();
            for (Map.Entry<String, JsonElement> entry : fields.entrySet()) addProvider(providers, entry, context);
            return Map.copyOf(providers);
        }

        private void addProvider(Map<String, Provider> providers, Map.Entry<String, JsonElement> entry, JsonDeserializationContext context) {
            String name = entry.getKey();
            if (name.equals("targetLanguage") || name.equals("priority")) return;
            JsonElement value = entry.getValue();
            if (value.isJsonObject()) providers.put(name.toUpperCase(Locale.ROOT), context.deserialize(value, Provider.class));
        }
    }

    private static final class Translation {

        private final Group subtitle;
        private final Group audio;

        private Translation(Group subtitle, Group audio) {
            this.subtitle = subtitle;
            this.audio = audio;
        }
    }

    private static String string(@Nullable JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString() ? element.getAsString().trim() : "";
    }
}
