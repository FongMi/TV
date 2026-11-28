package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.player.track.LangUtil;
import com.fongmi.android.tv.setting.chatgpt.ChatGptAccount;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import okhttp3.HttpUrl;

public final class SubtitleTranslationSetting {

    public static final List<String> TARGET_LANGUAGES = List.of("zh-TW", "zh-CN", "en", "ja", "ko", "es", "fr", "de", "pt", "vi", "id", "th");

    private static final String DEEPL_FREE_URL = "https://api-free.deepl.com/v2/translate";
    private static final String DEEPL_PRO_URL = "https://api.deepl.com/v2/translate";
    private static final String SELECTED = "service";
    private static final String PRIORITY = "priority";
    private static final String TARGET_LANGUAGE = "target_language";

    public enum Service {
        DEEPL(R.string.translation_deepl),
        GEMINI(R.string.translation_gemini, "gemini-3.5-flash-lite", "gemini-3.8-flash"),
        OPENAI(R.string.translation_openai, "gpt-6-luna", "gpt-6.1-terra", "gpt-6.2-sol"),
        CHATGPT(R.string.translation_chatgpt),
        CLAUDE(R.string.translation_claude, "claude-haiku-5-5", "claude-sonnet-5-5"),
        DEEPSEEK(R.string.translation_deepseek, "deepseek-flash", "deepseek-v4-pro"),
        DOUBAO(R.string.translation_doubao, "doubao-seed-2-1-lite-260915", "doubao-seed-2-1-pro-260915"),
        CLOUDFLARE(R.string.translation_cloudflare, "@cf/google/gemma-4-26b-a4b-it", "@cf/qwen/qwen3.8-27b"),
        INDEX_TRANSLATE(R.string.translation_index, "Index-Translate-35B-A3B"),
        MYMEMORY(R.string.translation_mymemory),
        GOOGLE_GTX(R.string.translation_google_gtx);

        @StringRes public final int label;
        private final List<String> models;

        Service(@StringRes int label, String... models) {
            this.label = label;
            this.models = List.of(models);
        }

        public boolean hasKey() {
            return switch (this) {
                case CHATGPT, INDEX_TRANSLATE, MYMEMORY, GOOGLE_GTX -> false;
                default -> true;
            };
        }

        public boolean hasModel() {
            return !models.isEmpty();
        }

        public List<String> getModels() {
            return hasModel() ? TranslationModelCatalog.models(name(), models) : models;
        }

        @Nullable
        public static Service find(@Nullable String name) {
            for (Service service : values()) if (service.name().equals(name)) return service;
            return null;
        }
    }

    public enum Field {
        ENDPOINT, KEY, MODEL
    }

    public record ServiceOption(Config config, boolean enabled) {

        public Service service() {
            return config.service();
        }

        public boolean isReady() {
            return enabled && SubtitleTranslationSetting.isReady(config);
        }
    }

    public record Config(Service service, String endpoint, String key, String model) {

        public Config {
            endpoint = service.hasKey() ? endpoint.strip() : "";
            key = service.hasKey() ? key.strip() : "";
            model = service.hasModel() ? model.strip() : "";
        }

        public String getDefaultEndpoint() {
            return switch (service) {
                case DEEPL -> key.endsWith(":fx") ? DEEPL_FREE_URL : DEEPL_PRO_URL;
                case GEMINI -> "https://generativelanguage.googleapis.com/v1beta";
                case OPENAI, CHATGPT -> "https://api.openai.com/v1";
                case CLAUDE -> "https://api.anthropic.com/v1";
                case DEEPSEEK -> "https://api.deepseek.com";
                case DOUBAO -> "https://ark.cn-beijing.volces.com/api/v3";
                case CLOUDFLARE -> "https://api.cloudflare.com/client/v4/accounts/<account-id>/ai";
                case INDEX_TRANSLATE -> "https://index-translate.bilibili.com/v1";
                case MYMEMORY -> "https://api.mymemory.translated.net/get";
                case GOOGLE_GTX -> "https://translate.googleapis.com/translate_a/single";
            };
        }

        @Nullable
        public HttpUrl getUrl() {
            if (service == Service.CLOUDFLARE) return isCloudflareAccount(endpoint) ? HttpUrl.get(getDefaultEndpoint().replace("<account-id>", endpoint)) : null;
            HttpUrl url = HttpUrl.parse(endpoint.isEmpty() ? getDefaultEndpoint() : endpoint);
            if (url == null) return null;
            String path = url.encodedPath();
            int end = path.length();
            while (end > 1 && path.charAt(end - 1) == '/') end--;
            return end == path.length() ? url : url.newBuilder().encodedPath(path.substring(0, end)).build();
        }

        public String getModel() {
            if (model.isEmpty()) return getDefaultModel();
            return service == Service.GEMINI && model.startsWith("models/") ? model.substring("models/".length()) : model;
        }

        public Config withResolvedModel() {
            if (!model.isEmpty()) return this;
            String resolved = getDefaultModel();
            return resolved.isEmpty() ? this : new Config(service, endpoint, key, resolved);
        }

        public String getDefaultModel() {
            if (!service.hasModel() || service == Service.OPENAI && !isOfficialOpenAi(getUrl())) return "";
            return service.getModels().get(0);
        }

        public static boolean isOfficialOpenAi(@Nullable HttpUrl endpoint) {
            return endpoint != null && "api.openai.com".equals(endpoint.host());
        }

        public static boolean isCloudflareAccount(String account) {
            return account.matches("[0-9a-fA-F]{32}");
        }

        @Nullable
        public Field validate() {
            HttpUrl url = getUrl();
            if (url == null || !url.encodedUsername().isEmpty() || !url.encodedPassword().isEmpty() || url.query() != null || url.fragment() != null) return Field.ENDPOINT;
            if (!url.isHttps() && (service != Service.OPENAI || !key.isEmpty())) return Field.ENDPOINT;
            if (requiresKey(url) && key.isEmpty()) return Field.KEY;
            if (key.chars().anyMatch(value -> value <= 32 || value >= 127)) return Field.KEY;
            if (service.hasModel() && getModel().isEmpty()) return Field.MODEL;
            if (service == Service.GEMINI && !getModel().matches("[A-Za-z0-9._-]+")) return Field.MODEL;
            if (service == Service.CLOUDFLARE && !service.getModels().contains(getModel())) return Field.MODEL;
            return null;
        }

        private boolean requiresKey(HttpUrl url) {
            return service.hasKey() && (service != Service.OPENAI || isOfficialOpenAi(url));
        }

        @Override
        public String toString() {
            return service.name();
        }
    }

    private SubtitleTranslationSetting() {
    }

    public static String getTargetLanguage() {
        String language = preferences().getString(TARGET_LANGUAGE, "");
        return TARGET_LANGUAGES.contains(language) ? language : LangUtil.getDeviceTranslationLanguage(App.get(), TARGET_LANGUAGES);
    }

    public static void putTargetLanguage(String language) {
        preferences().edit().putString(TARGET_LANGUAGE, language).apply();
    }

    @Nullable
    public static Config getPreferredConfig() {
        List<Config> ready = getReadyConfigs();
        return ready.isEmpty() ? null : ready.get(0);
    }

    public static List<Config> getReadyConfigs() {
        return getOptions().stream().filter(ServiceOption::isReady).map(ServiceOption::config).toList();
    }

    public static boolean isReady(Config config) {
        return config.service() == Service.CHATGPT ? ChatGptAccount.get().active() != null : config.validate() == null;
    }

    public static List<ServiceOption> getOptions() {
        Map<String, ?> values = preferences().getAll();
        return getPriority(values).stream().map(service -> getOption(values, service)).toList();
    }

    public static ServiceOption getOption(Service service) {
        return getOption(preferences().getAll(), service);
    }

    public static void putPriority(List<Service> services) {
        String priority = services.stream().map(Service::name).collect(Collectors.joining(","));
        preferences().edit().putString(PRIORITY, priority).apply();
    }

    public static boolean applyProbeOrder(List<ServiceOption> options, Map<Service, Long> timings) {
        if (timings.isEmpty() || !getOptions().equals(options)) return false;
        List<Service> order = TranslationServiceOrder.byProbeTime(options, ServiceOption::service, ServiceOption::isReady, timings);
        if (order.isEmpty()) return false;
        putPriority(order);
        return true;
    }

    public static Config getConfig(Service service) {
        return getConfig(preferences().getAll(), service);
    }

    public static void putConfig(Config config, boolean enabled) {
        String prefix = config.service().name() + "_";
        SharedPreferences.Editor editor = preferences().edit()
                .putString(prefix + "enabled", Boolean.toString(enabled))
                .putString(prefix + "endpoint", config.endpoint())
                .putString(prefix + "model", config.model());
        if (config.service().hasKey()) editor.putString(prefix + "key", config.key());
        editor.apply();
    }

    private static Config getConfig(Map<String, ?> values, Service service) {
        String prefix = service.name() + "_";
        String key = service.hasKey() ? getString(values, prefix + "key") : "";
        return new Config(service, getString(values, prefix + "endpoint"), key, getString(values, prefix + "model"));
    }

    private static ServiceOption getOption(Map<String, ?> values, Service service) {
        return new ServiceOption(getConfig(values, service), isEnabled(values, service));
    }

    private static List<Service> getPriority(Map<String, ?> values) {
        return TranslationServiceOrder.resolve(getString(values, PRIORITY), Service.values(), Service::find, service -> service.label);
    }

    private static boolean isEnabled(Map<String, ?> values, Service service) {
        String enabled = getString(values, service.name() + "_enabled");
        return enabled.isEmpty() ? service.name().equals(getString(values, SELECTED)) : Boolean.parseBoolean(enabled);
    }

    private static String getString(Map<String, ?> values, String key) {
        return values.get(key) instanceof String value ? value : "";
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("subtitle_translation_service", Context.MODE_PRIVATE);
    }
}
