package com.fongmi.android.tv.setting;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.fongmi.android.tv.App;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okio.BufferedSource;

public final class TranslationModelCatalog {

    private static final String URL = "https://github.com/FongMi/Release/releases/download/translation-models/models-v1.json";
    private static final String CONTENT = "content";
    private static final String CHECKED = "checked";
    private static final long REFRESH_INTERVAL = TimeUnit.HOURS.toMillis(24);
    private static final long RETRY_INTERVAL = TimeUnit.MINUTES.toMillis(15);
    private static final int SIZE_LIMIT = 32 * 1024;
    private static final Pattern ROUTE = Pattern.compile("[A-Z][A-Z0-9_]{0,31}");
    private static final Pattern MODEL = Pattern.compile("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,127}");
    private static final Pattern CLOUDFLARE_MODEL = Pattern.compile("@cf/" + MODEL.pattern() + "/" + MODEL.pattern());
    private static final Snapshot BUILT_IN = new Snapshot(0, Map.of());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder().followSslRedirects(false).callTimeout(12, TimeUnit.SECONDS).build();
    private static final List<Runnable> pendingListeners = new ArrayList<>();
    @Nullable private static Snapshot cached;
    private static boolean loading;
    private static long retryAfter;

    public static synchronized List<String> models(String route, List<String> defaults) {
        return snapshot().models().getOrDefault(route, defaults);
    }

    public static void refresh(Runnable onChanged) {
        refresh(CLIENT, onChanged);
    }

    static synchronized void refresh(Call.Factory calls, Runnable onChanged) {
        if (loading) {
            pendingListeners.add(onChanged);
            return;
        }
        SharedPreferences preferences = preferences();
        if (preferences == null || SystemClock.elapsedRealtime() < retryAfter) return;
        long age = System.currentTimeMillis() - preferences.getLong(CHECKED, 0);
        if (snapshot().revision() > 0 && age >= 0 && age < REFRESH_INTERVAL) return;
        loading = true;
        pendingListeners.add(onChanged);
        calls.newCall(new Request.Builder().url(URL).build()).enqueue(new Callback() {
            @Override
            public void onFailure(@NonNull Call call, @NonNull IOException error) {
                complete(preferences, null);
            }

            @Override
            public void onResponse(@NonNull Call call, @NonNull Response response) {
                Update update;
                try (response) {
                    update = readUpdate(response);
                } catch (IOException | JSONException error) {
                    update = null;
                }
                complete(preferences, update);
            }
        });
    }

    private static Update readUpdate(Response response) throws IOException, JSONException {
        if (!response.isSuccessful()) throw new IOException("Catalog HTTP " + response.code());
        BufferedSource source = response.body().source();
        if (source.request(SIZE_LIMIT + 1L)) throw new IOException("Catalog too large");
        String content = source.readUtf8();
        return new Update(parse(content), content);
    }

    private static void complete(SharedPreferences preferences, @Nullable Update update) {
        App.post(() -> applyUpdate(preferences, update).forEach(Runnable::run));
    }

    private static synchronized List<Runnable> applyUpdate(SharedPreferences preferences, @Nullable Update update) {
        List<Runnable> listeners = List.copyOf(pendingListeners);
        pendingListeners.clear();
        loading = false;
        Snapshot previous = snapshot();
        if (update == null || !previous.accepts(update.snapshot())) {
            retryAfter = SystemClock.elapsedRealtime() + RETRY_INTERVAL;
            return List.of();
        }
        Snapshot next = update.snapshot();
        cached = next;
        preferences.edit().putString(CONTENT, update.content()).putLong(CHECKED, System.currentTimeMillis()).apply();
        return next.models().equals(previous.models()) ? List.of() : listeners;
    }

    private static Snapshot snapshot() {
        if (cached != null) return cached;
        SharedPreferences preferences = preferences();
        if (preferences == null) return BUILT_IN;
        String content = preferences.getString(CONTENT, null);
        try {
            return cached = content == null ? BUILT_IN : parse(content);
        } catch (JSONException error) {
            return cached = BUILT_IN;
        }
    }

    @Nullable
    private static SharedPreferences preferences() {
        App app = App.get();
        return app == null ? null : app.getSharedPreferences("translation_model_catalog", Context.MODE_PRIVATE);
    }

    static Snapshot parse(String content) throws JSONException {
        if (content.getBytes(StandardCharsets.UTF_8).length > SIZE_LIMIT) throw new JSONException("Catalog too large");
        JSONObject catalog = new JSONObject(content);
        if (!Integer.valueOf(1).equals(catalog.get("schema")) || !(catalog.get("revision") instanceof Integer revision) || revision < 1) throw new JSONException("Unsupported translation model catalog");
        JSONObject routes = catalog.getJSONObject("models");
        Map<String, List<String>> models = new HashMap<>();
        var keys = routes.keys();
        while (keys.hasNext()) {
            String route = keys.next();
            if (!ROUTE.matcher(route).matches()) throw new JSONException("Invalid model route");
            models.put(route, parseModels(route, routes.getJSONArray(route)));
        }
        return new Snapshot(revision, Map.copyOf(models));
    }

    private static List<String> parseModels(String route, JSONArray array) throws JSONException {
        if (array.length() == 0 || array.length() > 40) throw new JSONException("Invalid model count");
        Pattern pattern = "CLOUDFLARE".equals(route) ? CLOUDFLARE_MODEL : MODEL;
        LinkedHashSet<String> models = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) addModel(models, pattern, array.get(i));
        return List.copyOf(models);
    }

    private static void addModel(LinkedHashSet<String> models, Pattern pattern, Object value) throws JSONException {
        if (!(value instanceof String model) || !pattern.matcher(model).matches() || !models.add(model)) throw new JSONException("Invalid model ID");
    }

    record Snapshot(int revision, Map<String, List<String>> models) {

        boolean accepts(Snapshot next) {
            return next.revision > revision || equals(next);
        }
    }

    private record Update(Snapshot snapshot, String content) {
    }
}
