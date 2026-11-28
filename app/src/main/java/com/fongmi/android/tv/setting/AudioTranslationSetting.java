package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.player.audio.AudioTranslationService;
import com.fongmi.android.tv.player.track.LangUtil;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class AudioTranslationSetting {

    private static final String PREFERRED = "preferred_service";
    private static final String PRIORITY = "priority";
    private static final String TARGET_LANGUAGE = "target_language";

    public static String getTargetLanguage() {
        String language = preferences().getString(TARGET_LANGUAGE, "");
        List<String> targets = AudioTranslationService.TARGET_LANGUAGES;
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
            return enabled && isConfigured();
        }

        private boolean isConfigured() {
            return service == AudioTranslationService.CLOUDFLARE ? prefetchConfig(selection("")).validate() == null : isValid(service, credentials);
        }

        public AudioTranslationService.Selection selection(String sourceLanguage) {
            return AudioTranslationSetting.selection(service, credentials, sourceLanguage, model);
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
        return getPriority(values).stream().filter(service -> service.canTranslate(canPrefetch, canRealtime))
                .filter(service -> getOption(values, service).isReady());
    }

    public static boolean isEnabled(AudioTranslationService service) {
        return isEnabled(preferences(), service);
    }

    private static boolean isEnabled(SharedPreferences values, AudioTranslationService service) {
        String enabled = values.getString(enabledKey(service), null);
        return enabled == null ? service.name().equals(values.getString(PREFERRED, "")) : Boolean.parseBoolean(enabled);
    }

    public static void putEnabled(AudioTranslationService service, boolean enabled) {
        preferences().edit().putString(enabledKey(service), Boolean.toString(enabled)).apply();
    }

    private static String enabledKey(AudioTranslationService service) {
        return service.name() + "_enabled";
    }

    public static List<ServiceOption> getOptions() {
        SharedPreferences values = preferences();
        return getPriority(values).stream().map(service -> getOption(values, service)).toList();
    }

    private static ServiceOption getOption(SharedPreferences values, AudioTranslationService service) {
        boolean enabled = isEnabled(values, service);
        if (service == AudioTranslationService.CLOUDFLARE) {
            var config = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.CLOUDFLARE);
            return new ServiceOption(service, cloudflareCredentials(config), enabled, config.getModel());
        }
        return new ServiceOption(service, getCredentials(service), enabled, "");
    }

    private static List<AudioTranslationService> getPriority(SharedPreferences values) {
        String priority = values.getString(PRIORITY, values.getString(PREFERRED, ""));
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
        ServiceOption option = getOption(preferences(), service);
        return option.isReady() ? option.selection(sourceLanguage) : null;
    }

    public static AudioTranslationService.Selection selection(AudioTranslationService service, Credentials credentials, String sourceLanguage, String model) {
        return new AudioTranslationService.Selection(service, credentials.key(), sourceLanguage,
                credentials.account().toLowerCase(Locale.ROOT), model);
    }

    public static String getModel(AudioTranslationService service) {
        return service == AudioTranslationService.CLOUDFLARE ? SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.CLOUDFLARE).getModel() : "";
    }

    public static boolean isValid(AudioTranslationService service, Credentials credentials) {
        return getCredentialError(service, credentials) == null;
    }

    @Nullable
    public static CredentialError getCredentialError(AudioTranslationService service, Credentials credentials) {
        if (credentials.key().isEmpty() || !credentials.key().chars().allMatch(value -> value > 32 && value < 127)) return CredentialError.KEY;
        return switch (service) {
            case DOUBAO -> credentials.key().startsWith("ark-") ? CredentialError.KEY_TYPE : null;
            case CLOUDFLARE -> SubtitleTranslationSetting.Config.isCloudflareAccount(credentials.account()) ? null : CredentialError.ACCOUNT;
            default -> null;
        };
    }

    public enum CredentialError {
        KEY, KEY_TYPE, ACCOUNT
    }

    public static Credentials getCredentials(AudioTranslationService service) {
        if (service == AudioTranslationService.CLOUDFLARE) {
            SubtitleTranslationSetting.Config config = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.CLOUDFLARE);
            return cloudflareCredentials(config);
        }
        Credentials stored = new Credentials(preferences().getString(keyFor(service), ""), "");
        if (service == AudioTranslationService.OPENAI && stored.key().isEmpty()) return getOpenAiCredentials();
        return stored;
    }

    private static Credentials cloudflareCredentials(SubtitleTranslationSetting.Config config) {
        return new Credentials(config.key(), config.endpoint());
    }

    private static Credentials getOpenAiCredentials() {
        SubtitleTranslationSetting.Config config = SubtitleTranslationSetting.getConfig(SubtitleTranslationSetting.Service.OPENAI);
        var url = config.getUrl();
        if (config.validate() != null || url == null || !"api.openai.com".equals(url.host()) || !url.isHttps() || url.port() != 443) return new Credentials("", "");
        return new Credentials(config.key(), "");
    }

    public static void putCredentials(AudioTranslationService service, Credentials credentials) {
        if (service == AudioTranslationService.CLOUDFLARE) {
            var previous = SubtitleTranslationSetting.getOption(SubtitleTranslationSetting.Service.CLOUDFLARE);
            SubtitleTranslationSetting.putConfig(new SubtitleTranslationSetting.Config(previous.service(), credentials.account(), credentials.key(), previous.config().model()), previous.enabled());
            return;
        }
        preferences().edit().putString(keyFor(service), credentials.key()).apply();
    }

    public static SubtitleTranslationSetting.Config prefetchConfig(AudioTranslationService.Selection selection) {
        if (selection.service() == AudioTranslationService.CLOUDFLARE) {
            return new SubtitleTranslationSetting.Config(SubtitleTranslationSetting.Service.CLOUDFLARE, selection.account(), selection.key(), selection.model());
        }
        return new SubtitleTranslationSetting.Config(SubtitleTranslationSetting.Service.OPENAI, "", selection.key(), "");
    }

    private static String keyFor(AudioTranslationService service) {
        return service == AudioTranslationService.DOUBAO ? "doubao_voice_key" : service.name() + "_key";
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("audio_translation_service", Context.MODE_PRIVATE);
    }
}
