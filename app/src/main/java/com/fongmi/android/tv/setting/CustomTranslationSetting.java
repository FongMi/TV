package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Service;
import com.fongmi.android.tv.bean.Service.Group;
import com.fongmi.android.tv.bean.Service.Provider;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.github.catvod.utils.Crypto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class CustomTranslationSetting {

    private static final String CUSTOM = "CUSTOM";

    public enum Mode {
        SUBTITLE, AUDIO;

        private Group group(Service service) {
            return this == SUBTITLE ? service.getSubtitleTranslation() : service.getAudioTranslation();
        }

        private Provider provider(Service service) {
            return group(service).getProvider(CUSTOM);
        }
    }

    private final Service service;
    private final String configScope;

    private CustomTranslationSetting(Service service, String url) {
        this.service = service;
        boolean hasConfiguredService = hasConfiguredEndpoint(Mode.SUBTITLE) || hasConfiguredEndpoint(Mode.AUDIO);
        configScope = hasConfiguredService && !url.isEmpty() ? Crypto.sha256(url) + "_" : "";
    }

    public static CustomTranslationSetting current() {
        var selected = VodConfig.get().getSelectedConfig();
        return selected == null ? new CustomTranslationSetting(Service.EMPTY, "") : new CustomTranslationSetting(selected.getService(), Objects.toString(selected.getUrl(), ""));
    }

    private boolean hasConfiguredEndpoint(Mode mode) {
        return !mode.provider(service).getEndpoint().isEmpty();
    }

    boolean usesConfiguredOrder(Mode mode) {
        return hasConfiguredEndpoint(mode) && !mode.group(service).getPriority().isEmpty();
    }

    List<String> priority(Mode mode, String saved) {
        if (!saved.isEmpty() && !usesConfiguredOrder(mode)) return List.of(saved.split(","));
        List<String> priority = mode.group(service).getPriority();
        if (!hasConfiguredEndpoint(mode) || priority.contains(CUSTOM)) return priority;
        List<String> order = new ArrayList<>(priority);
        order.add(CUSTOM);
        return order;
    }

    Service service() {
        return service;
    }

    private Config defaults(Mode mode) {
        Provider provider = mode.provider(service);
        String endpoint = provider.getEndpoint();
        return config(endpoint, endpoint.isEmpty() ? "" : provider.getKey());
    }

    public Config connection(Mode mode) {
        Config defaults = defaults(mode);
        String prefix = connectionScope(mode);
        Map<String, ?> values = preferences().getAll();
        String endpoint = values.get(prefix + "endpoint") instanceof String url ? url : defaults.endpoint();
        Config connection = config(endpoint, "");
        String origin = endpointKey(connection);
        if (origin.equals(values.get(prefix + "key_endpoint")) && values.get(prefix + "key") instanceof String key) return config(endpoint, key);
        return origin.equals(endpointKey(defaults)) ? config(endpoint, defaults.key()) : connection;
    }

    private String connectionScope(Mode mode) {
        return (hasConfiguredEndpoint(mode) ? configScope : "local_") + mode.name() + "_";
    }

    public boolean isEnabled(Mode mode) {
        return preferences().getBoolean(enabledKey(mode), hasConfiguredEndpoint(mode));
    }

    public boolean isCurrent(Mode mode) {
        CustomTranslationSetting current = current();
        return connectionScope(mode).equals(current.connectionScope(mode)) && defaults(mode).equals(current.defaults(mode));
    }

    public boolean save(Mode mode, Config draft, boolean enabled) {
        if (!isCurrent(mode) || draft.validate() != null) return false;
        SharedPreferences.Editor edit = preferences().edit();
        saveConnection(edit, mode, draft);
        saveEnabled(edit, mode, enabled);
        edit.apply();
        return true;
    }

    public boolean saveEnabled(Mode mode, boolean enabled) {
        if (!isCurrent(mode)) return false;
        SharedPreferences.Editor edit = preferences().edit();
        saveEnabled(edit, mode, enabled);
        edit.apply();
        return true;
    }

    private void saveConnection(SharedPreferences.Editor edit, Mode mode, Config draft) {
        Config defaults = defaults(mode);
        String prefix = connectionScope(mode);
        String endpoint = endpointKey(draft);
        boolean usesDefaultEndpoint = endpointKey(defaults).equals(endpoint);
        if (usesDefaultEndpoint) edit.remove(prefix + "endpoint");
        else edit.putString(prefix + "endpoint", draft.endpoint());
        String defaultKey = usesDefaultEndpoint ? defaults.key() : "";
        if (draft.key().equals(defaultKey)) edit.remove(prefix + "key").remove(prefix + "key_endpoint");
        else edit.putString(prefix + "key", draft.key()).putString(prefix + "key_endpoint", endpoint);
    }

    private void saveEnabled(SharedPreferences.Editor edit, Mode mode, boolean enabled) {
        String key = enabledKey(mode);
        if (enabled == hasConfiguredEndpoint(mode)) edit.remove(key);
        else edit.putBoolean(key, enabled);
    }

    private String enabledKey(Mode mode) {
        return connectionScope(mode) + "enabled";
    }

    private static String endpointKey(Config config) {
        var url = config.getUrl();
        return url == null ? config.endpoint() : url.toString();
    }

    public static Config config(String endpoint, String key) {
        return new Config(SubtitleTranslationSetting.Service.CUSTOM, endpoint, key, "");
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("custom_translation_service", Context.MODE_PRIVATE);
    }
}
