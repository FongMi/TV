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

        @Nullable
        public ValidationError validate() {
            if (service == AudioTranslationService.CLOUDFLARE) return validateCloudflare();
            if (credentials.key().isEmpty() || !credentials.key().chars().allMatch(value -> value > 32 && value < 127)) return ValidationError.KEY;
            return service == AudioTranslationService.DOUBAO && credentials.key().startsWith("ark-") ? ValidationError.KEY_TYPE : null;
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
            return new AudioTranslationService.Selection(service, credentials.key(), sourceLanguage, normalizedAccount(), model);
        }

        private String normalizedAccount() {
            return credentials.account().toLowerCase(Locale.ROOT);
        }
    }

    private AudioTranslationSetting() {
    }

    @Nullable
    public static AudioTranslationService getPreferredService(boolean canPrefetch, boolean canRealtime) {
        return readyServices(canPrefetch, canRealtime).findFirst().orElse(null);
    }

    public static List<AudioTranslationService> getReadyServices(boolean canPrefetch, boolean canRealtime) {
        return readyServices(canPrefetch, canRealtime).toList();
    }

    private static Stream<AudioTranslationService> readyServices(boolean canPrefetch, boolean canRealtime) {
        if (!canPrefetch && !canRealtime) return Stream.empty();
        SharedPreferences values = preferences();
        Service config = configuredServices();
        return getPriority(values, config.getAudioTranslation()).stream().filter(service -> service.canTranslate(canPrefetch, canRealtime))
                .filter(service -> resolveOption(values, service, config, null).isReady());
    }

    public static boolean isEnabled(AudioTranslationService service) {
        return isEnabled(preferences(), service, configuredServices().getAudioTranslation().getProvider(service.name()));
    }

    private static boolean isEnabled(SharedPreferences values, AudioTranslationService service, Provider provider) {
        String enabled = values.getString(enabledKey(service), null);
        return enabled == null ? !provider.getKey().isEmpty() : Boolean.parseBoolean(enabled);
    }

    public static void putEnabled(AudioTranslationService service, boolean enabled) {
        preferences().edit().putString(enabledKey(service), Boolean.toString(enabled)).apply();
    }

    private static String enabledKey(AudioTranslationService service) {
        return service.name() + "_enabled";
    }

    public static List<ServiceOption> getOptions() {
        SharedPreferences values = preferences();
        Service config = configuredServices();
        return getPriority(values, config.getAudioTranslation()).stream().map(service -> resolveOption(values, service, config, null)).toList();
    }

    public static ServiceOption getOption(AudioTranslationService service) {
        return resolveOption(preferences(), service, configuredServices(), null);
    }

    public static ServiceOption resolveOption(AudioTranslationService service, Credentials draft) {
        return resolveOption(preferences(), service, configuredServices(), draft);
    }

    private static ServiceOption resolveOption(SharedPreferences values, AudioTranslationService service, Service config, @Nullable Credentials draft) {
        Provider provider = config.getAudioTranslation().getProvider(service.name());
        boolean enabled = isEnabled(values, service, provider);
        if (service == AudioTranslationService.CLOUDFLARE) return resolveCloudflare(config.getSubtitleTranslation(), provider, draft, enabled);
        Credentials credentials = draft == null ? getStoredCredentials(values, service) : draft;
        String key = provider.getKey();
        if (credentials.key().isEmpty() && !key.isEmpty()) credentials = new Credentials(key, "");
        if (credentials.key().isEmpty() && service == AudioTranslationService.OPENAI) credentials = getOpenAiCredentials(config.getSubtitleTranslation());
        return new ServiceOption(service, credentials, enabled, "");
    }

    private static ServiceOption resolveCloudflare(Group subtitles, Provider provider, @Nullable Credentials draft, boolean enabled) {
        var subtitleService = SubtitleTranslationSetting.Service.CLOUDFLARE;
        Config local = SubtitleTranslationSetting.getLocalConfig(subtitleService);
        if (draft != null) local = cloudflareConfig(draft.account(), draft.key(), local.model());
        Config shared = SubtitleTranslationSetting.resolve(local, subtitles.getProvider(subtitleService.name()));
        Credentials configured = new Credentials(provider.getKey(), provider.getAccountId());
        boolean hasAudioConnection = !configured.key().isEmpty() || !configured.account().isEmpty();
        Credentials credentials = !local.hasConnection() && hasAudioConnection ? configured : cloudflareCredentials(shared);
        String audioModel = provider.getModel();
        String model = audioModel.isEmpty() ? shared.getModel() : audioModel;
        return new ServiceOption(AudioTranslationService.CLOUDFLARE, credentials, enabled, model);
    }

    private static List<AudioTranslationService> getPriority(SharedPreferences values, Group group) {
        String saved = values.getString(PRIORITY, null);
        List<String> priority = saved == null ? group.getPriority() : TranslationServiceOrder.parsePreference(saved);
        return TranslationServiceOrder.resolve(priority, AudioTranslationService.values(), AudioTranslationService::find, service -> service.label);
    }

    public static void putPriority(List<AudioTranslationService> services) {
        String priority = services.stream().map(AudioTranslationService::name).collect(Collectors.joining(","));
        preferences().edit().putString(PRIORITY, priority).apply();
    }

    public static boolean applyProbeOrder(List<ServiceOption> options, Map<AudioTranslationService, Long> timings) {
        if (timings.isEmpty() || !getOptions().equals(options)) return false;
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
        KEY, KEY_TYPE, ACCOUNT, MODEL
    }

    public static Credentials getLocalCredentials(AudioTranslationService service) {
        if (service == AudioTranslationService.CLOUDFLARE) {
            Config local = SubtitleTranslationSetting.getLocalConfig(SubtitleTranslationSetting.Service.CLOUDFLARE);
            return cloudflareCredentials(local);
        }
        return getStoredCredentials(preferences(), service);
    }

    private static Credentials getStoredCredentials(SharedPreferences values, AudioTranslationService service) {
        return new Credentials(values.getString(keyFor(service), ""), "");
    }

    private static Credentials cloudflareCredentials(Config config) {
        return new Credentials(config.key(), config.endpoint());
    }

    private static Credentials getOpenAiCredentials(Group subtitles) {
        Config config = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.OPENAI, subtitles);
        var url = config.getUrl();
        if (config.validate() != null || !Config.isOfficialOpenAi(url) || !url.isHttps() || url.port() != 443) return new Credentials("", "");
        return new Credentials(config.key(), "");
    }

    public static void putCredentials(AudioTranslationService service, Credentials credentials) {
        if (service == AudioTranslationService.CLOUDFLARE) {
            SubtitleTranslationSetting.putConnection(cloudflareConfig(credentials.account(), credentials.key(), ""));
            return;
        }
        preferences().edit().putString(keyFor(service), credentials.key()).apply();
    }

    public static Config prefetchConfig(AudioTranslationService.Selection selection) {
        if (selection.service() == AudioTranslationService.CLOUDFLARE) return cloudflareConfig(selection.account(), selection.key(), selection.model());
        return new Config(SubtitleTranslationSetting.Service.OPENAI, "", selection.key(), "");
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
