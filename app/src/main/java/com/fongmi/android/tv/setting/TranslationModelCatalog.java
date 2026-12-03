package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.LruCache;
import android.util.Log;

import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Config;
import com.fongmi.android.tv.setting.SubtitleTranslationSetting.Service;
import com.fongmi.android.tv.utils.SubtitleTranslationHttp;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okio.ByteString;

public final class TranslationModelCatalog {

    private static final long REFRESH_INTERVAL = TimeUnit.HOURS.toMillis(24);
    private static final long RETRY_INTERVAL = TimeUnit.MINUTES.toMillis(15);
    private static final String TAG = "TranslationModelCatalog";
    private static final OkHttpClient CLIENT = SubtitleTranslationHttp.newBuilder().dispatcher(new Dispatcher()).callTimeout(12, TimeUnit.SECONDS).build();
    private static final Snapshot EMPTY = new Snapshot(List.of(), 0, false);
    private static final LruCache<String, Snapshot> cache = new LruCache<>(16);
    private static final Map<String, List<Runnable>> pending = new HashMap<>();
    private static final Map<Service, String> latest = new EnumMap<>(Service.class);

    private TranslationModelCatalog() {
    }

    public static synchronized List<String> models(Config config) {
        HttpUrl url = TranslationModelSource.url(config);
        if (url == null || App.get() == null) return List.of();
        String source = fingerprint(config, url);
        return snapshot(config.service(), source).models();
    }

    public static void refresh(Config config, Runnable onChanged) {
        refresh(CLIENT, config, onChanged);
    }

    static synchronized void refresh(Call.Factory calls, Config config, Runnable onChanged) {
        HttpUrl url = TranslationModelSource.url(config);
        if (url == null || App.get() == null) return;
        String source = fingerprint(config, url);
        latest.put(config.service(), source);
        List<Runnable> listeners = pending.get(source);
        if (listeners != null) {
            listeners.add(onChanged);
            return;
        }
        Snapshot previous = snapshot(config.service(), source);
        long age = System.currentTimeMillis() - previous.checked();
        if (previous.checked() > 0 && age >= 0 && age < (previous.failed() ? RETRY_INTERVAL : REFRESH_INTERVAL)) return;
        pending.put(source, new ArrayList<>(List.of(onChanged)));
        CLIENT.dispatcher().executorService().execute(() -> fetch(calls, config, url, source));
    }

    private static void fetch(Call.Factory calls, Config config, HttpUrl url, String source) {
        List<String> models;
        try {
            models = TranslationModelSource.fetch(calls, config, url);
        } catch (IOException | JSONException error) {
            Log.w(TAG, "Could not refresh " + config.service() + " models (" + error.getClass().getSimpleName() + ")");
            models = null;
        }
        List<Runnable> listeners = complete(config.service(), source, models);
        if (!listeners.isEmpty()) App.post(() -> listeners.forEach(Runnable::run));
    }

    private static synchronized List<Runnable> complete(Service service, String source, @Nullable List<String> models) {
        List<Runnable> listeners = pending.remove(source);
        Snapshot previous = snapshot(service, source);
        long checked = System.currentTimeMillis();
        boolean failed = models == null;
        cache.put(source, new Snapshot(failed ? previous.models() : models, checked, failed));
        if (failed) return List.of();
        if (source.equals(latest.get(service))) saveSnapshot(service, source, models, checked);
        return models.equals(previous.models()) ? List.of() : listeners;
    }

    private static void saveSnapshot(Service service, String source, List<String> models, long checked) {
        String prefix = service.name() + "_";
        preferences().edit().putString(prefix + "source", source).putString(prefix + "models", new JSONArray(models).toString()).putLong(prefix + "checked", checked).apply();
    }

    private static Snapshot snapshot(Service service, String source) {
        Snapshot snapshot = cache.get(source);
        if (snapshot != null) return snapshot;
        SharedPreferences preferences = preferences();
        if (!source.equals(preferences.getString(service.name() + "_source", ""))) return EMPTY;
        try {
            JSONArray values = new JSONArray(preferences.getString(service.name() + "_models", "[]"));
            List<String> models = new ArrayList<>();
            for (int i = 0; i < values.length(); i++) models.add(values.getString(i));
            snapshot = new Snapshot(List.copyOf(models), preferences.getLong(service.name() + "_checked", 0), false);
            cache.put(source, snapshot);
            return snapshot;
        } catch (JSONException error) {
            return EMPTY;
        }
    }

    private static String fingerprint(Config config, HttpUrl url) {
        return ByteString.encodeUtf8(config.service().name() + "\n" + url + "\n" + config.key()).sha256().hex();
    }

    private static SharedPreferences preferences() {
        return App.get().getSharedPreferences("translation_provider_models", Context.MODE_PRIVATE);
    }

    private record Snapshot(List<String> models, long checked, boolean failed) {
    }
}
