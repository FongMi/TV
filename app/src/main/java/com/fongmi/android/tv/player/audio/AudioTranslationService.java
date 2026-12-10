package com.fongmi.android.tv.player.audio;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.media3.common.C;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;

import com.fongmi.android.tv.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;

public enum AudioTranslationService {

    OPENAI(R.string.translation_openai),
    DOUBAO(R.string.translation_doubao),
    CLOUDFLARE(R.string.translation_cloudflare),
    GEMINI(R.string.translation_gemini),
    CUSTOM(R.string.translation_custom_service);

    public static final List<String> TARGET_LANGUAGES = List.of("en", "zh-CN", "zh-TW");
    public static final List<String> DOUBAO_SOURCE_LANGUAGES = List.of(
            "auto", "en", "ja", "ko", "zh", "fr", "de", "es", "pt", "ru", "ar", "id", "th", "vi",
            "it", "nl", "ro", "pl", "cs", "sk", "bg", "uk", "lt", "lv", "el", "ga", "ca", "is",
            "da", "sv", "no", "fi", "et", "hu", "ms", "fil", "tr", "fa", "hi", "ur", "bn", "pa",
            "kk", "uz", "az", "my", "km", "jv", "sw", "yue-CN", "sh-CN", "nan", "lany", "hak",
            "shaanxi", "jilu", "jlua", "sc");

    @StringRes public final int label;

    AudioTranslationService(@StringRes int label) {
        this.label = label;
    }

    public boolean supportsPrefetch() {
        return this == OPENAI || this == CLOUDFLARE || this == GEMINI || this == CUSTOM;
    }

    public boolean supportsRealtime() {
        return this != CLOUDFLARE;
    }

    public boolean isCustom() {
        return this == CUSTOM;
    }

    public boolean canTranslate(boolean canPrefetch, boolean canRealtime) {
        return (canPrefetch && supportsPrefetch()) || (canRealtime && supportsRealtime());
    }

    @Nullable
    public static AudioTranslationService find(@Nullable String name) {
        for (AudioTranslationService service : values()) if (service.name().equals(name)) return service;
        return null;
    }

    public List<String> sourceLanguages() {
        return this == DOUBAO ? DOUBAO_SOURCE_LANGUAGES : List.of();
    }

    public record Route(AudioTranslationService service, boolean prefetch, String sourceLanguage) {

        public static List<Route> forPlayback(List<AudioTranslationService> services, boolean canPrefetch, boolean canRealtime, String sourceLanguage, @Nullable String trackLanguage, String targetLanguage) {
            AudioTranslationService first = services.get(0);
            boolean prefetchFirst = canPrefetch && first.supportsPrefetch();
            Route primary = sourceLanguage.isEmpty() ? resolve(first, prefetchFirst, trackLanguage) : new Route(first, prefetchFirst, sourceLanguage);
            boolean allowRealtime = canRealtime && TARGET_LANGUAGES.contains(targetLanguage);
            if (!primary.prefetch() && !allowRealtime) return List.of();
            String language = sourceLanguage.isEmpty() || "auto".equals(sourceLanguage) ? trackLanguage : sourceLanguage;
            List<Route> routes = new ArrayList<>();
            addRoute(routes, primary, allowRealtime);
            for (AudioTranslationService service : services.subList(1, services.size())) {
                boolean prefetch = canPrefetch && service.supportsPrefetch();
                if (!prefetch && !allowRealtime) continue;
                addRoute(routes, resolve(service, prefetch, language), allowRealtime);
            }
            return List.copyOf(routes);
        }

        private static void addRoute(List<Route> routes, Route route, boolean allowRealtime) {
            routes.add(route);
            if (route.service().isCustom() && route.prefetch() && allowRealtime) routes.add(new Route(route.service(), false, route.sourceLanguage()));
        }

        public static Route resolve(AudioTranslationService service, boolean prefetch, @Nullable String language) {
            if (service.isCustom() || prefetch && (service == OPENAI || service == CLOUDFLARE)) return new Route(service, prefetch, languageTag(language));
            if (prefetch || service.sourceLanguages().isEmpty()) return new Route(service, prefetch, "");
            String source = service.trackLanguage(language);
            return new Route(service, false, source.isEmpty() ? "auto" : source);
        }
    }

    private static String languageTag(@Nullable String language) {
        if (language == null || language.isBlank() || language.equals("auto")) return "";
        String tag = Locale.forLanguageTag(language).toLanguageTag();
        return tag.equals("und") ? "" : tag;
    }

    public record Selection(AudioTranslationService service, String key, String sourceLanguage, String account, String model, String targetLanguage) {

        public Selection(AudioTranslationService service, String key, String sourceLanguage, String account, String model) {
            this(service, key, sourceLanguage, account, model, "zh-TW");
        }

        public Selection(AudioTranslationService service, String key, String sourceLanguage) {
            this(service, key, sourceLanguage, "", "");
        }

        public Selection withTargetLanguage(String language) {
            return new Selection(service, key, sourceLanguage, account, model, language);
        }

        Selection withSourceLanguage(String language) {
            return new Selection(service, key, language, account, model, targetLanguage);
        }

        AudioTranslationProtocol protocol() {
            String language = Locale.forLanguageTag(targetLanguage).getLanguage();
            return switch (service) {
                case OPENAI -> new OpenAiAudioTranslation(key, language);
                case DOUBAO -> new DoubaoAudioTranslation(key, sourceLanguage, language);
                case GEMINI -> new GeminiAudioTranslation(key, targetLanguage);
                case CUSTOM -> new CustomRealtimeAudioTranslation(account, key, sourceLanguage, targetLanguage);
                case CLOUDFLARE -> throw new IllegalStateException("Service uses timed audio windows");
            };
        }

        @Override
        public String toString() {
            return service.name();
        }
    }

    @Nullable
    public static String selectedAudioLanguage(Tracks tracks) {
        TrackSelectionOverride selection = selectedAudioTrack(tracks);
        return selection == null ? null : selection.mediaTrackGroup.getFormat(selection.trackIndices.get(0)).language;
    }

    @Nullable
    public static TrackSelectionOverride selectedAudioTrack(Tracks tracks) {
        for (Tracks.Group group : tracks.getGroups()) {
            if (group.getType() != C.TRACK_TYPE_AUDIO || !group.isSelected()) continue;
            for (int index = 0; index < group.length; index++) if (group.isTrackSelected(index)) return new TrackSelectionOverride(group.getMediaTrackGroup(), index);
        }
        return null;
    }

    public String trackLanguage(@Nullable String languageTag) {
        if (isCustom()) return languageTag(languageTag);
        if (languageTag == null) return "";
        List<String> languages = sourceLanguages();
        for (String code : languages) if (code.equalsIgnoreCase(languageTag)) return code;
        Locale locale = Locale.forLanguageTag(languageTag);
        String language = locale.getLanguage();
        if (this == DOUBAO && language.equals("yue")) return "yue-CN";
        if (languages.contains(language)) return language;
        if (language.length() != 3) return "";
        return languages.stream().filter(code -> matchesIso3(code, language)).findFirst().orElse("");
    }

    private static boolean matchesIso3(String code, String language) {
        try {
            return Locale.forLanguageTag(code).getISO3Language().equals(language);
        } catch (MissingResourceException e) {
            return false;
        }
    }
}
