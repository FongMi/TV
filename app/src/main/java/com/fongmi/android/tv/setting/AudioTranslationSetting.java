package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Service;
import com.fongmi.android.tv.bean.Service.Group;
import com.fongmi.android.tv.bean.Service.Provider;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.CustomTranslationSetting.Mode;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class AudioTranslationSetting {

    private static final String PRIORITY = "priority";
    private static final String TARGET_LANGUAGE = "target_language";

    public static String getTargetLanguage() {
        String language = preferences().getString(TARGET_LANGUAGE, "");
        List<String> targets = AudioTranslationService.TARGET_LANGUAGES;
        if (!targets.contains(language)) language = configuredServices().getAudioTranslation().getTargetLanguage();
        return targets.contains(language) ? language : LangUtil.getDeviceTranslationLanguage(App.get(), targets);
    }

    public static void putTargetLanguage(String language) {
        preferences().edit().putString(TARGET_LANGUAGE, language).apply();
    }

    public record Credentials(String key, String account) {

        @Override
        public String toString() {
            return AudioTranslationSetting.Credentials.class.getSimpleName();
        }
    }

    public record ServiceOption(AudioTranslationService service, Credentials credentials, boolean enabled, String model) {

        public boolean isReady() {
            return enabled && validate() == null;
        }

        private boolean canTranslate(boolean canPrefetch, boolean canRealtime) {
            return service.canTranslate(canPrefetch, canRealtime) && isReady();
        }

        @Nullable
        public ValidationError validate() {
            if (service == AudioTranslationService.CLOUDFLARE) return validateCloudflare();
            if (service.isCustom()) return validateCustom();
            if (credentials.key().isEmpty() || !credentials.key().chars().allMatch(value -> value > 32 && value < 127)) return ValidationError.KEY;
            return service == AudioTranslationService.DOUBAO && credentials.key().startsWith("ark-") ? ValidationError.KEY_TYPE : null;
        }

        @Nullable
        private ValidationError validateCustom() {
            SubtitleTranslationSetting.Field error = CustomTranslationSetting.config(credentials.account(), credentials.key()).validate();
            if (error == null) return null;
            return error == SubtitleTranslationSetting.Field.KEY ? ValidationError.KEY : ValidationError.ENDPOINT;
        }

        @Nullable
        private ValidationError validateCloudflare() {
            SubtitleTranslationSetting.Field error = cloudflareConfig(normalizedAccount(), credentials.key(), model).validate();
            if (error == null) return null;
            return switch (error) {
                case KEY -> ValidationError.KEY;
                case ENDPOINT -> ValidationError.ACCOUNT;
                case MODEL -> ValidationError.MODEL;
            };
        }

        public AudioTranslationService.Selection selection(String sourceLanguage) {
            String account = service.isCustom() ? credentials.account() : normalizedAccount();
            return new AudioTranslationService.Selection(service, credentials.key(), sourceLanguage, account, model);
        }

        private String normalizedAccount() {
            return credentials.account().toLowerCase(Locale.ROOT);
        }
    }

    private AudioTranslationSetting() {
    }

    public static List<AudioTranslationService> getReadyServices(boolean canPrefetch, boolean canRealtime) {
        if (!canPrefetch && !canRealtime) return List.of();
        return options().filter(option -> option.canTranslate(canPrefetch, canRealtime)).map(ServiceOption::service).toList();
    }

    private static boolean isEnabled(SharedPreferences values, AudioTranslationService service, boolean defaultEnabled) {
        String enabled = values.getString(enabledKey(service), null);
        return enabled == null ? defaultEnabled : Boolean.parseBoolean(enabled);
    }

    public static void putEnabled(AudioTranslationService service, boolean enabled) {
        if (service.isCustom()) {
            CustomTranslationSetting.current().saveEnabled(Mode.AUDIO, enabled);
            return;
        }
        preferences().edit().putString(enabledKey(service), Boolean.toString(enabled)).apply();
    }

    private static String enabledKey(AudioTranslationService service) {
        return service.name() + "_enabled";
    }

    public static List<ServiceOption> getOptions() {
        return options().toList();
    }

    private static Stream<ServiceOption> options() {
        SharedPreferences values = preferences();
        CustomTranslationSetting custom = CustomTranslationSetting.current();
        List<String> priority = custom.priority(Mode.AUDIO, values.getString(PRIORITY, ""));
        return TranslationServiceOrder.orderedServices(priority, AudioTranslationService.values(), AudioTranslationService::find, service -> service.label)
                .map(service -> resolveOption(values, service, custom, null));
    }

    public static ServiceOption getOption(AudioTranslationService service) {
        return resolveOption(preferences(), service, CustomTranslationSetting.current(), null);
    }

    public static ServiceOption resolveOption(AudioTranslationService service, Credentials draft) {
        return resolveOption(preferences(), service, CustomTranslationSetting.current(), draft);
    }

    private static ServiceOption resolveOption(SharedPreferences values, AudioTranslationService service, CustomTranslationSetting custom, @Nullable Credentials draft) {
        if (service.isCustom()) return resolveCustomOption(custom, draft);
        Service config = custom.service();
        Provider provider = config.getAudioTranslation().getProvider(service.name());
        Group subtitles = config.getSubtitleTranslation();
        if (service == AudioTranslationService.CLOUDFLARE) return resolveCloudflare(values, subtitles, provider, draft);
        String key = provider.getKey();
        Credentials credentials = draft == null ? getStoredCredentials(values, service) : draft;
        if (credentials.key().isEmpty() && !key.isEmpty()) credentials = new Credentials(key, "");
        if (service == AudioTranslationService.GEMINI) return resolveGemini(values, subtitles, provider, credentials);
        if (service == AudioTranslationService.OPENAI) return resolveOpenAi(values, subtitles, provider, credentials);
        return new ServiceOption(service, credentials, isEnabled(values, service, !key.isEmpty()), "");
    }

    private static ServiceOption resolveOpenAi(SharedPreferences values, Group subtitles, Provider provider, Credentials credentials) {
        boolean defaultEnabled = !provider.getKey().isEmpty();
        if (credentials.key().isEmpty()) {
            credentials = getOpenAiCredentials(subtitles);
            defaultEnabled = !credentials.key().isEmpty();
        }
        return new ServiceOption(AudioTranslationService.OPENAI, credentials, isEnabled(values, AudioTranslationService.OPENAI, defaultEnabled), "");
    }

    private static ServiceOption resolveGemini(SharedPreferences values, Group subtitles, Provider provider, Credentials credentials) {
        Config shared = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.GEMINI, subtitles);
        boolean official = Config.isOfficialGemini(shared.getUrl());
        boolean inheritedKey = credentials.key().isEmpty() && official && shared.validate() == null;
        if (inheritedKey) credentials = new Credentials(shared.key(), "");
        String model = provider.getModel();
        if (model.isEmpty() && official) model = shared.getModel();
        boolean enabled = isEnabled(values, AudioTranslationService.GEMINI, inheritedKey || !provider.getKey().isEmpty());
        return new ServiceOption(AudioTranslationService.GEMINI, credentials, enabled, model);
    }

    private static ServiceOption resolveCustomOption(CustomTranslationSetting custom, @Nullable Credentials draft) {
        Config connection = draft == null ? custom.connection(Mode.AUDIO) : CustomTranslationSetting.config(draft.account(), draft.key());
        return new ServiceOption(AudioTranslationService.CUSTOM, credentialsOf(connection), custom.isEnabled(Mode.AUDIO), "");
    }

    private static ServiceOption resolveCloudflare(SharedPreferences values, Group subtitles, Provider provider, @Nullable Credentials draft) {
        var subtitleService = SubtitleTranslationSetting.Service.CLOUDFLARE;
        Config local = SubtitleTranslationSetting.getLocalConfig(subtitleService);
        if (draft != null) local = cloudflareConfig(draft.account(), draft.key(), local.model());
        Config shared = SubtitleTranslationSetting.resolve(local, subtitles.getProvider(subtitleService.name()));
        Credentials configured = new Credentials(provider.getKey(), provider.getAccountId());
        boolean hasAudioConnection = !configured.key().isEmpty() || !configured.account().isEmpty();
        Credentials credentials = !local.hasConnection() && hasAudioConnection ? configured : credentialsOf(shared);
        String audioModel = provider.getModel();
        String model = audioModel.isEmpty() ? shared.getModel() : audioModel;
        boolean defaultEnabled = !configured.key().isEmpty() || cloudflareConfig(credentials.account(), credentials.key(), model).validate() == null;
        boolean enabled = isEnabled(values, AudioTranslationService.CLOUDFLARE, defaultEnabled);
        return new ServiceOption(AudioTranslationService.CLOUDFLARE, credentials, enabled, model);
    }

    public static void putPriority(List<AudioTranslationService> services) {
        String priority = services.stream().map(AudioTranslationService::name).collect(Collectors.joining(","));
        preferences().edit().putString(PRIORITY, priority).apply();
    }

    public static boolean applyProbeOrder(List<ServiceOption> options, Map<AudioTranslationService, Long> timings) {
        if (usesConfiguredOrder() || timings.isEmpty() || !getOptions().equals(options)) return false;
        List<AudioTranslationService> order = TranslationServiceOrder.byProbeTime(options, ServiceOption::service, ServiceOption::isReady, timings);
        if (order.isEmpty()) return false;
        putPriority(order);
        return true;
    }

    @Nullable
    public static AudioTranslationService.Selection select(AudioTranslationService service, String sourceLanguage) {
        ServiceOption option = getOption(service);
        return option.isReady() ? option.selection(sourceLanguage) : null;
    }

    public enum ValidationError {
        KEY, KEY_TYPE, ACCOUNT, MODEL, ENDPOINT
    }

    public static Credentials getLocalCredentials(AudioTranslationService service) {
        if (service.isCustom()) return credentialsOf(CustomTranslationSetting.current().connection(Mode.AUDIO));
        if (service == AudioTranslationService.CLOUDFLARE) {
            Config local = SubtitleTranslationSetting.getLocalConfig(SubtitleTranslationSetting.Service.CLOUDFLARE);
            return credentialsOf(local);
        }
        return getStoredCredentials(preferences(), service);
    }

    private static Credentials getStoredCredentials(SharedPreferences values, AudioTranslationService service) {
        return new Credentials(values.getString(keyFor(service), ""), "");
    }

    private static Credentials credentialsOf(Config config) {
        return new Credentials(config.key(), config.endpoint());
    }

    private static Credentials getOpenAiCredentials(Group subtitles) {
        Config config = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.OPENAI, subtitles);
        var url = config.getUrl();
        if (config.validate() != null || !Config.isOfficialOpenAi(url) || !url.isHttps() || url.port() != 443) return new Credentials("", "");
        return new Credentials(config.key(), "");
    }

    public static void putCredentials(AudioTranslationService service, Credentials credentials) {
        if (service.isCustom()) {
            CustomTranslationSetting custom = CustomTranslationSetting.current();
            custom.save(Mode.AUDIO, CustomTranslationSetting.config(credentials.account(), credentials.key()), custom.isEnabled(Mode.AUDIO));
            return;
        }
        if (service == AudioTranslationService.CLOUDFLARE) {
            SubtitleTranslationSetting.putConnection(cloudflareConfig(credentials.account(), credentials.key(), ""));
            return;
        }
        preferences().edit().putString(keyFor(service), credentials.key()).apply();
    }

    public static Config prefetchConfig(AudioTranslationService.Selection selection) {
        if (selection.service() == AudioTranslationService.CUSTOM) return CustomTranslationSetting.config(selection.account(), selection.key());
        if (selection.service() == AudioTranslationService.CLOUDFLARE) return cloudflareConfig(selection.account(), selection.key(), selection.model());
        if (selection.service() == AudioTranslationService.GEMINI) return new Config(SubtitleTranslationSetting.Service.GEMINI, "", selection.key(), selection.model());
        return new Config(SubtitleTranslationSetting.Service.OPENAI, "", selection.key(), "");
    }

    public static List<String> getGeminiVocabulary() {
        return configuredServices().getAudioTranslation().getProvider(AudioTranslationService.GEMINI.name()).getCustomVocabulary();
    }

    public static boolean usesConfiguredOrder() {
        return CustomTranslationSetting.current().usesConfiguredOrder(Mode.AUDIO);
    }

    private static Config cloudflareConfig(String account, String key, String model) {
        return new Config(SubtitleTranslationSetting.Service.CLOUDFLARE, account, key, model);
    }

    private static String keyFor(AudioTranslationService service) {
        return service == AudioTranslationService.DOUBAO ? "doubao_voice_key" : service.name() + "_key";
    }

    private static Service configuredServices() {
        return VodConfig.get().getService();
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("audio_translation_service", Context.MODE_PRIVATE);
    }
}
