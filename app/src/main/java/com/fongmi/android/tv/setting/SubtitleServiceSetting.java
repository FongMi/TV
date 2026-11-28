package com.fongmi.android.tv.setting;

import android.content.SharedPreferences;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.config.VodConfig;
import com.github.catvod.utils.Prefers;

import java.util.Arrays;
import java.util.List;

public final class SubtitleServiceSetting {

    private static final String ASSRT_TOKEN = "subtitle_search_token";

    public static List<Option> getOptions() {
        return Arrays.stream(Service.values()).map(SubtitleServiceSetting::getOption).toList();
    }

    public static List<Option> getReadyOptions() {
        return getOptions().stream().filter(Option::isReady).toList();
    }

    public static Option getOption(Service service) {
        return new Option(service, Prefers.getBoolean(service.preference("enabled"), true), getEffectiveToken(service, getToken(service)));
    }

    public static boolean canEnable(Service service, String token) {
        return service.isTokenValid(getEffectiveToken(service, token.trim()));
    }

    public static void put(Service service, boolean enabled, String token) {
        SharedPreferences.Editor editor = Prefers.getPrefers().edit().putBoolean(service.preference("enabled"), enabled);
        if (service.needsToken) editor.putString(getTokenKey(service), token.trim());
        editor.apply();
    }

    public static String getToken(Service service) {
        return service.needsToken ? Prefers.getString(getTokenKey(service)).trim() : "";
    }

    private static String getTokenKey(Service service) {
        return service == Service.ASSRT ? ASSRT_TOKEN : service.preference("token");
    }

    private static String getEffectiveToken(Service service, String token) {
        if (service != Service.ASSRT || !token.isEmpty()) return token;
        token = VodConfig.get().getConfig().getAssrt();
        return token == null ? "" : token.trim();
    }

    public enum Service {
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
                case SUBTITLEDB, GESTDOWN, SUBDL, OPENSUBTITLES, SUBSOURCE -> true;
                case SHOOTER, ASSRT, SUBTIS -> false;
            };
        }

        private String preference(String field) {
            return "subtitle_service_" + key + "_" + field;
        }

        private boolean isTokenValid(String token) {
            if (needsToken && token.isEmpty()) return false;
            if (this == OPENSUBTITLES || this == SUBSOURCE) return token.chars().allMatch(value -> value >= 32 && value < 127);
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
