package com.fongmi.android.tv.setting;

import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.github.catvod.utils.Prefers;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public final class SubtitleServiceSetting {

    private static final String ASSRT_TOKEN = "subtitle_search_token";

    public static List<Option> getOptions() {
        var config = VodConfig.get().getService();
        Comparator<Service> order = Comparator.comparing(SubtitleServiceSetting::hasChineseName).reversed()
                .thenComparing(service -> service.needsToken)
                .thenComparing(TranslationServiceOrder.byDisplayName(service -> service.label));
        return Arrays.stream(Service.values()).sorted(order)
                .map(service -> getOption(service, config.getSubtitleToken(service.name()))).toList();
    }

    private static boolean hasChineseName(Service service) {
        String name = App.get().getString(service.label);
        return name.codePoints().anyMatch(codePoint -> Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN);
    }

    public static List<Option> getReadyOptions() {
        return getOptions().stream().filter(Option::isReady).toList();
    }

    public static Option getOption(Service service) {
        return getOption(service, VodConfig.get().getService().getSubtitleToken(service.name()));
    }

    private static Option getOption(Service service, String configuredToken) {
        String token = getEffectiveToken(service, getToken(service), configuredToken);
        boolean enabled = Prefers.getBoolean(service.preference("enabled"), service.isTokenValid(token));
        return new Option(service, enabled, token);
    }

    public static boolean canEnable(Service service, @Nullable String editedToken) {
        String configuredToken = VodConfig.get().getService().getSubtitleToken(service.name());
        String localToken = editedToken == null ? getToken(service) : editedToken.trim();
        return service.isTokenValid(getEffectiveToken(service, localToken, configuredToken));
    }

    public static void put(Service service, boolean enabled, @Nullable String editedToken) {
        SharedPreferences.Editor editor = Prefers.getPrefers().edit().putBoolean(service.preference("enabled"), enabled);
        if (service.needsToken && editedToken != null) {
            String key = getTokenKey(service);
            String token = editedToken.trim();
            if (token.isEmpty()) editor.remove(key);
            else editor.putString(key, token);
        }
        editor.apply();
    }

    public static String getToken(Service service) {
        return service.needsToken ? Prefers.getString(getTokenKey(service)).trim() : "";
    }

    private static String getTokenKey(Service service) {
        return service == Service.ASSRT ? ASSRT_TOKEN : service.preference("token");
    }

    private static String getEffectiveToken(Service service, String token, String configuredToken) {
        if (!service.needsToken) return "";
        return token.isEmpty() ? configuredToken : token;
    }

    public enum Service {
        XUNLEI(R.string.subtitle_service_xunlei, "xunlei", false),
        SHOOTER(R.string.subtitle_service_shooter, "shooter", false),
        ASSRT(R.string.subtitle_service_assrt, "assrt", true),
        SUBTITLEDB(R.string.subtitle_service_subtitledb, "subtitledb", false),
        GESTDOWN(R.string.subtitle_service_gestdown, "gestdown", false),
        SUBTIS(R.string.subtitle_service_subtis, "subtis", false),
        SUBDL(R.string.subtitle_service_subdl, "subdl", true),
        OPENSUBTITLES(R.string.subtitle_service_opensubtitles, "opensubtitles", true),
        SUBSOURCE(R.string.subtitle_service_subsource, "subsource", true);

        public final int label;
        public final boolean needsToken;
        private final String key;

        Service(int label, String key, boolean needsToken) {
            this.label = label;
            this.key = key;
            this.needsToken = needsToken;
        }

        public boolean supportsEpisodes() {
            return switch (this) {
                case XUNLEI, SUBTITLEDB, GESTDOWN, SUBDL, OPENSUBTITLES, SUBSOURCE -> true;
                case SHOOTER, ASSRT, SUBTIS -> false;
            };
        }

        private String preference(String field) {
            return "subtitle_service_" + key + "_" + field;
        }

        private boolean isTokenValid(String token) {
            if (needsToken && token.isEmpty()) return false;
            if (this == ASSRT || this == OPENSUBTITLES || this == SUBSOURCE) return token.chars().allMatch(value -> value >= 32 && value < 127);
            return true;
        }
    }

    public record Option(Service service, boolean enabled, String token) {
        public boolean isReady() {
            return enabled && service.isTokenValid(token);
        }

        @Override
        public String toString() {
            return service.name();
        }
    }
}
